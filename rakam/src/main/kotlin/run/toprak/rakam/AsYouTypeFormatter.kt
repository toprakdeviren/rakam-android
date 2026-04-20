package run.toprak.rakam

/**
 * Progressive formatter — feeds keystrokes one at a time and returns
 * the display string after each. Holds an opaque native handle;
 * implements [AutoCloseable] so callers can `use { }` it.
 *
 *     AsYouTypeFormatter("US").use { f ->
 *         f.input('4')   // "4"
 *         f.input('1')   // "41"
 *         f.input('5')   // "415"
 *         f.input('5')   // "(415) 5"
 *     }
 */
class AsYouTypeFormatter(region: String) : AutoCloseable {

    private var handle: Long = NativeBridge.aytfNew(region)
    private var disposed = false

    /** Feed a single character; non-ASCII chars are ignored natively. */
    fun input(ch: Char): String {
        check(!disposed) { "AsYouTypeFormatter already closed" }
        return NativeBridge.aytfInput(handle, ch.code)
    }

    /** Reset to empty state; the region sticks. */
    fun reset() {
        check(!disposed) { "AsYouTypeFormatter already closed" }
        NativeBridge.aytfReset(handle)
    }

    override fun close() {
        if (disposed) return
        NativeBridge.aytfFree(handle)
        handle = 0
        disposed = true
    }
}
