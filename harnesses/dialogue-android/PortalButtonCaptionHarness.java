package studio.gba.qa;

import java.util.Locale;

public final class PortalButtonCaptionHarness {
    private static final Locale SPANISH=Locale.forLanguageTag("es-MX");
    private static final String BUTTON="android.widget.Button";
    private static final String TERRAIN="Editar terreno de Studio";
    private static void check(boolean ok){if(!ok)throw new AssertionError("exact QA button caption");}

    public static void main(String[] args){
        check(PortalButtonCaption.matches(BUTTON,TERRAIN,TERRAIN,SPANISH));
        check(PortalButtonCaption.matches(BUTTON,"EDITAR TERRENO DE STUDIO",TERRAIN,SPANISH));
        check(PortalButtonCaption.matches(BUTTON,"AÑADIR AL BORRADOR","Añadir al borrador",SPANISH));
        check(!PortalButtonCaption.matches(BUTTON,"Editar TERRENO de Studio",TERRAIN,SPANISH));
        check(!PortalButtonCaption.matches(BUTTON,"EDITAR TERRENO DE STUDIO…",TERRAIN,SPANISH));
        check(!PortalButtonCaption.matches("android.widget.TextView","EDITAR TERRENO DE STUDIO",TERRAIN,SPANISH));
        check(!PortalButtonCaption.matches(BUTTON,"EDITAR EVENTOS DE STUDIO",TERRAIN,SPANISH));
        System.out.println("STUDIO_PORTAL_EXACT_MATERIAL_BUTTON_CAPTIONS_OK");
    }
}
