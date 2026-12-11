"""Read Mode-0 text BG pixels from already captured VRAM/PRAM/registers, no ROM.
No frame appearance, scripts, sprites/OAM, blending, or capture I/O.
"""
from dataclasses import dataclass
from struct import unpack_from

@dataclass(frozen=True)
class Bg:
    number: int
    control: int
    hofs: int
    vofs: int

def word(a,off):
    return unpack_from("<H",a,off)[0]

def sample(vram,pram,bg,x,y):
    control=bg.control
    if control & 0x00c0:
        raise ValueError("8bpp or mosaic backgrounds outside this oracle")
    mode=control>>14 & 3
    wide,high=(64 if mode&1 else 32),(64 if mode&2 else 32)
    x=(bg.hofs+x) % (wide*8)
    y=(bg.vofs+y) % (high*8)
    tx,ty=x//8,y//8
    screenblock=(control>>8 & 31)+(tx//32)+(ty//32)*(wide//32)
    if screenblock >=32:
        raise ValueError("screenblock outside mode-0 BG VRAM")
    tile_entry=word(vram,screenblock*2048+2*((ty%32)*32+tx%32))
    dx,dy=x%8,y%8
    if tile_entry&1024: dx=7-dx
    if tile_entry&2048: dy=7-dy
    char_offset=(control>>2 & 3)*16384+(tile_entry&1023)*32+dy*4+dx//2
    if char_offset>=65536:
        raise ValueError("tile address outside mode-0 BG VRAM")
    pixel=(vram[char_offset]>>(4*(dx%2)))&15
    return None if pixel==0 else word(pram,((tile_entry>>12)*16+pixel)*2)&0x7fff

def render(vram,pram,bgs,width,height,x=0,y=0):
    if len(vram)<65536 or len(pram)<512 or not 0<width<=512 or not 0<height<=512:
        raise ValueError("insufficient snapshot or invalid rectangle")
    ordered=sorted(bgs,key=lambda bg:(bg.control&3,bg.number))
    nums={bg.number for bg in ordered}
    if len(nums)!=len(ordered) or not nums <= {0,1,2,3}:
        raise ValueError("invalid BG IDs")
    backdrop=word(pram,0)&0x7fff
    return tuple(next((p for bg in ordered if (p:=sample(vram,pram,bg,i,j)) is not None),backdrop)
        for j in range(y,y+height) for i in range(x,x+width))

if __name__=="__main__":
    from struct import pack_into
    vram=bytearray(65536)
    palette=bytearray(512)
    P=lambda index,value:pack_into("<H",palette,index*2,value)
    T=lambda block,x,y,value:pack_into("<H",vram,block*2048+(y*32+x)*2,value)
    P(0,0x4210); P(1,0x001f); P(33,0x03e0); P(113,0x7c00);P(194,0xffff)
    vram[32]=0x01                                   # tile 1: nibble [1,0]
    vram[2*32]=0x10                                 # tile 2: nibble [0,1]
    vram[640*32+31]=0x01                            # flipped -> x1,y0, palette 7
    vram[1023*32]=0x20                              # max tile, high nibble color 2
    for y in range(32):
        for x in range(32):
            T(29,x,y,0x0001)
            T(28,x,y,0x2002)
            T(30,x,y,0x0000)
    bg1=Bg(1,1|(29<<8),0,0)
    bg2=Bg(2,2|(28<<8),0,0)
    bg3=Bg(3,3|(30<<8),0,0)
    sample_full=render(vram,palette,[bg3,bg2,bg1],16,16)
    expected=tuple(0x001f if x%8==0 and y%8==0 else (0x03e0 if x%8==1 and y%8==0 else 0x4210)
        for y in range(16) for x in range(16))
    assert sample_full==expected
    # Same colour channel with upper and lower nonzero, distinguish hardware order.
    T(28,0,0,0x2001)
    assert render(vram,palette,[bg2,bg1],1,1)==(0x001f,)
    assert render(vram,palette,[Bg(2,1|(28<<8),0,0),bg1],1,1)==(0x001f,)
    assert render(vram,palette,[Bg(2,0|(28<<8),0,0),bg1],1,1)==(0x03e0,)
    # Scroll wraps, flips are applied within a tile, not to the map positions.
    T(29,31,31,0x7e80)
    assert render(vram,palette,[Bg(1,bg1.control,249,248)],1,1)==(0x7c00,)
    assert render(vram,palette,[Bg(1,bg1.control,505,504)],1,1)==(0x7c00,)
    T(29,0,0,0xc3ff)
    assert render(vram,palette,[bg1],2,1)==(0x4210,0x7fff)
    # 64x64 bank indexing: fourth screenblock, independently selected by XY.
    T(27,0,0,0x0001)
    assert render(vram,palette,[Bg(1,1|(24<<8)|(3<<14),256,256)],1,1)==(0x001f,)
    print("PASS independent Mode0 BG oracle synthetic screenblocks, priority, scroll, transparency, flips and RGB555")
