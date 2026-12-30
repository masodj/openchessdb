package cz.openchessdb;

import java.util.prefs.Preferences;

/** Started as a program of its own by {@link PortableTest}: what a portable start does to the settings can only be seen in a run that begins with it. */
public final class PortableProbe {
    private PortableProbe() {}

    public static void main(String[] args) throws Exception {
        Portable.init();
        Preferences settings = Preferences.userNodeForPackage(OpenChessDB.class);
        System.out.println("had=" + settings.get("language", "none"));
        settings.put("probe", "written");
        settings.flush();
        System.out.println("inUse=" + PortablePreferences.inUse() + " data=" + Portable.data());
    }
}
