package studio.gba.core;

/** A reversible visual metatile choice on the exact, independently tested bedroom profile. */
public final class BedroomMetatileDraft {
    private final FireRedMapReader.Preview preview;
    private RomMapView.Cell pending;

    public BedroomMetatileDraft(FireRedMapReader.Preview preview) { this.preview=preview; }

    public boolean choose(int x,int y,int replacementId) {
        if(preview==null||preview.collisionPolicy==null||!preview.collisionPolicy.canBlock(x,y))
            return false;
        RomMapView.Cell stock=preview.structure.map.cell(x,y);
        if(!FireRedMapReader.witnessedBedroomVariant(x,y,stock.raw,replacementId))return false;
        pending=new RomMapView.Cell(x,y,(stock.raw&~0x3ff)|replacementId);
        return true;
    }

    public RomMapView.Cell pending() { return pending; }
    public void undo() { pending=null; }
}
