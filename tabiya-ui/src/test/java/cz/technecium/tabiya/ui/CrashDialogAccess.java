package cz.technecium.tabiya.ui;

/** Lets tests of other packages reach the text of the crash dialog. */
public final class CrashDialogAccess {
    private CrashDialogAccess() {}

    public static String message(Throwable error) {
        return CrashDialog.message(error);
    }
}
