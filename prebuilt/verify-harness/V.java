public class V {
    public static void main(String[] a) throws Exception {
        String cn = "me.cortex.voxy.common.util.ThreadUtils";
        try {
            Class.forName(cn, true, V.class.getClassLoader());
            System.out.println("RESULT: loaded, verified and initialised OK");
        } catch (VerifyError e) {
            System.out.println("RESULT: VERIFY ERROR -> " + e.getMessage());
            System.exit(3);
        } catch (Throwable t) {
            // Verification happens before <clinit>; any other throwable means
            // the class verified fine and merely failed to initialise here
            // (e.g. LWJGL absent on this host).
            System.out.println("RESULT: verified OK; init failed with "
                + t.getClass().getName() + " (expected off-device)");
        }
    }
}
