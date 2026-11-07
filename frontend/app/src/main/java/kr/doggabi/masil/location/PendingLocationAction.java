package kr.doggabi.masil.location;

/** One user intent; a late permission result cannot revive a cancelled screen action. */
public final class PendingLocationAction {
    private Runnable action;
    private boolean granted;
    public boolean begin(Runnable next) {
        if (action != null) return false;
        action = next; granted = false; return true;
    }
    public void result(boolean allowed) {
        if (!allowed) cancel();
        else if (action != null) granted = true;
    }
    public void resume() {
        if (!granted || action == null) return;
        Runnable next = action;
        cancel();
        next.run();
    }
    public boolean pending() { return action != null; }
    public void cancel() { action = null; granted = false; }
}
