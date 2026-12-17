package studio.gba.qa;

/** AOSP DocumentsUI's NavigationViewManager sets the localized drawer_open description. */
final class PickerNavigation {
    static boolean documents(String pkg){
        return "com.android.documentsui".equals(pkg)||"com.google.android.documentsui".equals(pkg);
    }
    static boolean drawer(String pkg,String description,String open){
        return documents(pkg)&&!open.isEmpty()&&open.equals(description);
    }
    static boolean rootsList(String pkg,String id){
        return documents(pkg)&&((pkg+":id/roots_list").equals(id)
            ||(pkg+":id/drawer_roots").equals(id));
    }
    static boolean save(String pkg,String id,String caption){
        return documents(pkg)&&((pkg+":id/button_save").equals(id)||"Save".equalsIgnoreCase(caption));
    }
}
