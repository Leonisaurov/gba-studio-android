package studio.gba.qa;

final class PickerNavigationHarness {
    private static void check(boolean pass){
        if(!pass)throw new AssertionError("DocumentsUI selection predicate");
    }
    public static void main(String[] args){
        final String a="com.android.documentsui", g="com.google.android.documentsui";
        check(PickerNavigation.drawer(a,"Show roots","Show roots"));
        check(PickerNavigation.drawer(g,"Afficher les racines","Afficher les racines"));
        check(!PickerNavigation.drawer(a,"Hide roots","Show roots"));
        check(!PickerNavigation.drawer(a,"",""));
        check(!PickerNavigation.drawer("android","Show roots","Show roots"));
        check(PickerNavigation.rootsList(a,a+":id/roots_list"));
        check(!PickerNavigation.rootsList(a,a+":id/toolbar"));
        check(!PickerNavigation.rootsList(a,g+":id/roots_list"));
        check(PickerNavigation.save(a,a+":id/button_save","Enregistrer"));
        check(PickerNavigation.save(g,g+":id/other","SAVE"));
        check(!PickerNavigation.save("android",a+":id/button_save","Save"));
        check(!PickerNavigation.save(a,null,"Save as"));
        System.out.println("STUDIO_DOCUMENTS_UI_PREDICATES_OK");
    }
}
