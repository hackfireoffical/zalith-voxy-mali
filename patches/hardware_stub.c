/*
 * Minimal libhardware.so stub for the Kopper Zink (Mesa 26) renderer plugin.
 *
 * Mesa 26 links libhardware for its QCOM gralloc backend, but libhardware is
 * NOT in Android's app-accessible public.libraries.txt, so an app cannot load
 * the system copy. Mesa's own android_stub returns 0 (success) while leaving
 * *module untouched, which makes u_gralloc_qcom_create proceed on a bogus
 * pointer. Returning -1 instead makes the backend fail cleanly and lets
 * u_gralloc fall through to U_GRALLOC_TYPE_FALLBACK -- the same situation
 * Mesa 23 was in, since it never linked libhardware at all.
 */
struct hw_module_t;

int hw_get_module(const char *id, const struct hw_module_t **module)
{
    (void) id;
    if (module) *module = 0;
    return -1;
}
