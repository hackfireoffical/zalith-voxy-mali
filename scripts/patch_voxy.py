#!/usr/bin/env python3
"""
Patch Voxy's ThreadUtils so its libc load actually fails safely on Android.

Voxy guards `APIUtil.apiCreateLibrary("libc.so.6")` with `catch (Exception)`,
but LWJGL raises UnsatisfiedLinkError -- an Error, not an Exception -- so on
Bionic (Android) and musl the error escapes <clinit> and kills the game.
Voxy already intends to tolerate this: the handler logs and leaves
schedSetaffinity = 0.

The fix is one 2-byte change: repoint that exception-table entry's catch_type
from java/lang/Exception to java/lang/Throwable. Both are already in the
constant pool (other methods in the same class catch Throwable).

Usage: patch_voxy.py <in.jar> <out.jar>
"""
import shutil
import struct
import sys
import zipfile

TARGET = "me/cortex/voxy/common/util/ThreadUtils.class"

# constant pool tag -> fixed payload size (None = variable, handled inline)
FIXED = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4,
         12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}


def parse_pool(b, off):
    """Returns (entries, offset_after_pool). entries[i] = (tag, payload_bytes)."""
    count = struct.unpack_from(">H", b, off)[0]
    off += 2
    entries = {}
    i = 1
    while i < count:
        tag = b[off]
        off += 1
        if tag == 1:  # Utf8
            ln = struct.unpack_from(">H", b, off)[0]
            entries[i] = (tag, b[off + 2:off + 2 + ln])
            off += 2 + ln
        else:
            size = FIXED[tag]
            entries[i] = (tag, b[off:off + size])
            off += size
        i += 2 if tag in (5, 6) else 1  # long/double occupy two slots
    return entries, off


def class_index_for(entries, name):
    """Find CONSTANT_Class index whose name Utf8 == name."""
    for idx, (tag, payload) in entries.items():
        if tag == 7:
            name_idx = struct.unpack(">H", payload)[0]
            if entries[name_idx][1] == name.encode():
                return idx
    return None


def utf8_index(entries, s):
    for idx, (tag, payload) in entries.items():
        if tag == 1 and payload == s.encode():
            return idx
    return None


def patch(data):
    assert data[:4] == b"\xca\xfe\xba\xbe", "not a class file"
    entries, off = parse_pool(data, 8)

    exc_idx = class_index_for(entries, "java/lang/Exception")
    thr_idx = class_index_for(entries, "java/lang/Throwable")
    if exc_idx is None:
        raise SystemExit("java/lang/Exception not in constant pool")
    if thr_idx is None:
        raise SystemExit("java/lang/Throwable not in constant pool -- would need to add it")
    print(f"  CP: java/lang/Exception=#{exc_idx}  java/lang/Throwable=#{thr_idx}")

    code_utf8 = utf8_index(entries, "Code")
    clinit_utf8 = utf8_index(entries, "<clinit>")

    off += 6  # access_flags, this_class, super_class
    ifaces = struct.unpack_from(">H", data, off)[0]
    off += 2 + 2 * ifaces

    out = bytearray(data)
    patched = 0

    def skip_attrs(off):
        n = struct.unpack_from(">H", data, off)[0]
        off += 2
        for _ in range(n):
            ln = struct.unpack_from(">I", data, off + 2)[0]
            off += 6 + ln
        return off

    # fields
    nf = struct.unpack_from(">H", data, off)[0]
    off += 2
    for _ in range(nf):
        off += 6
        off = skip_attrs(off)

    # methods
    nm = struct.unpack_from(">H", data, off)[0]
    off += 2
    for _ in range(nm):
        name_idx = struct.unpack_from(">H", data, off + 2)[0]
        off += 6
        na = struct.unpack_from(">H", data, off)[0]
        off += 2
        for _ in range(na):
            a_name = struct.unpack_from(">H", data, off)[0]
            a_len = struct.unpack_from(">I", data, off + 2)[0]
            body = off + 6
            if a_name == code_utf8 and name_idx == clinit_utf8:
                p = body + 4  # max_stack, max_locals
                code_len = struct.unpack_from(">I", data, p)[0]
                p += 4 + code_len
                et_len = struct.unpack_from(">H", data, p)[0]
                p += 2
                for _ in range(et_len):
                    start, end, handler, ctype = struct.unpack_from(">HHHH", data, p)
                    if ctype == exc_idx:
                        struct.pack_into(">H", out, p + 6, thr_idx)
                        print(f"  <clinit> exception_table [{start}..{end}) handler={handler}: "
                              f"catch_type #{ctype} (Exception) -> #{thr_idx} (Throwable)")
                        patched += 1
                    p += 8

                # The verifier also records the handler's stack type in
                # StackMapTable. Leaving it as Exception yields, at class load:
                #   VerifyError: Stack map does not match the one at exception
                #   handler 104 -- Throwable is not assignable to Exception
                # so the Object verification_type_info must be repointed too.
                na2 = struct.unpack_from(">H", data, p)[0]
                p += 2
                for _ in range(na2):
                    sub_name = struct.unpack_from(">H", data, p)[0]
                    sub_len = struct.unpack_from(">I", data, p + 2)[0]
                    sub_body = p + 6
                    if entries[sub_name][1] == b"StackMapTable":
                        blob = bytes(data[sub_body:sub_body + sub_len])
                        # Object_variable_info: tag 7 (ITEM_Object) + u2 cpool index
                        needle = b"\x07" + struct.pack(">H", exc_idx)
                        repl = b"\x07" + struct.pack(">H", thr_idx)
                        hits = blob.count(needle)
                        if hits != 1:
                            raise SystemExit(
                                f"expected exactly 1 StackMapTable ref to Exception, found {hits}")
                        out[sub_body:sub_body + sub_len] = blob.replace(needle, repl)
                        print(f"  <clinit> StackMapTable: Object #{exc_idx} (Exception) "
                              f"-> #{thr_idx} (Throwable)")
                        patched += 1
                    p = sub_body + sub_len
            off = body + a_len
    if patched != 2:
        raise SystemExit(f"expected 2 edits (exception_table + StackMapTable), made {patched}")
    return bytes(out)


def main():
    src, dst = sys.argv[1], sys.argv[2]
    shutil.copy(src, dst)
    with zipfile.ZipFile(src) as zin:
        original = zin.read(TARGET)
    print(f"patching {TARGET} ({len(original)} bytes)")
    new = patch(original)

    # rewrite the jar, swapping the single entry and preserving everything else
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            payload = zin.read(item.filename)
            if item.filename == TARGET:
                payload = new
            zout.writestr(item, payload)
    print(f"wrote {dst}")


if __name__ == "__main__":
    main()
