package top.izuna.foliaandroid;

/** JNI entry point into the bundled Node.js runtime (libnode.so, Node 22 from nodejs-mobile). */
public final class NodeBridge {
    static {
        System.loadLibrary("node");
        System.loadLibrary("folia-node-bridge");
    }

    private NodeBridge() {}

    /**
     * Runs node::Start on the calling thread (blocking until Node exits).
     *
     * @param arguments argv, e.g. {"node", "/data/.../main.js"}
     * @param nodePath  NODE_PATH value
     * @param tmpDir    TMPDIR for os.tmpdir()
     */
    public static native int startNode(String[] arguments, String nodePath, String tmpDir, boolean redirectLogcat);
}
