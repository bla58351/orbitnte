"""Build sparse UI descriptors from local QA frames. Full screen data stays outside the APK."""
from pathlib import Path
from PIL import Image
import struct
from io import BytesIO
from functools import lru_cache

root = Path(__file__).resolve().parents[1]
frames = root / ".tools/screens"
data = root / "app/src/main/assets/mobile.dat"
@lru_cache(3)
def pixels(name):
    # approximate the projection and Android filtered resampling
    if not (frames/(name+".png")).exists():
        return Image.frombytes('L',(1200,540),(frames/(name+".gray")).read_bytes())
    original = Image.open(frames/(name+".png"))
    assert original.size == (2800, 1260)
    return original.convert('L').resize((1800,810),Image.Resampling.BILINEAR).resize((1200,540),Image.Resampling.BILINEAR)

# Center and extent only define the training window. Runtime searches for the actual match.
regions = """
world guide 706 33 26 24
world phone 977 34 18 21
world season 751 34 25 23
world city 189 33 23 21
world jump 926 326 41 45
world dodge 929 410 37 46
world attackA 847 364 60 61
world ultA 773 330 47 47
exited attackB 847 364 57 53
world joy 182 358 29 30
fight0 exit 58 22 18 19
fight0 enemies 110 155 68 16
after win 524 90 74 19
toBox gem 560 255 15 16
boxClose loot 670 258 97 19
portal door 631 259 21 20
challenge domainLabel 81 31 69 19
challenge enter 828 421 60 24
challenge titleExp0 742 79 76 30
collect prompt 527 160 72 21
collect cost40 339 313 41 18
collect single 438 313 56 22
collect double 671 314 78 21
complete result 524 132 85 23
complete retry 636 402 75 22
complete leave 392 402 32 20
expEntry teleport 882 412 64 22
expEntry domainMap 868 80 79 15
handbook manual 127 33 66 20
handbook activeTab 90 149 19 19
handbook domainTab 90 265 17 23
activity activePage 216 97 34 34
activity claimPink 283 375 44 18
active20 activeBox 391 93 22 22
reward dismiss 525 415 105 16
hud1 dailyLogin 525 422 110 17
game4 login 525 425 59 18
handbook close 970 33 20 20
domains list 263 220 175 189
domains exp 198 83 96 20
domains skill 321 83 93 18
domains disc 441 83 94 18
domains curtain 563 83 43 18
domains hunt 925 83 73 19
domains tour 683 83 76 18
domains go 934 154 55 22
domHunt huntList 881 146 63 22
domTour tourList 495 123 103 16
domSkill skillPage 261 372 125 21
domDisc discPage 261 372 125 21
domCurtain curtainPage 261 372 62 20
domains expPage 261 372 122 21
menu envelope 883 438 22 16
menu cityApp 883 195 23 21
menu menuBar 820 438 28 23
mail mailbox 92 33 69 19
mail claimMail 159 433 74 21
season seasonHome 125 33 70 22
season tasksTab 91 155 22 24
sTasks seasonPage 124 34 71 21
sTasks seasonAll 868 406 75 21
cityFull cafe 383 280 85 33
cityFull cityHome 192 30 66 18
coffee cafePage 116 28 65 17
coffee cash 210 428 73 21
coffee lightClose 984 28 21 21
newfight1 enemiesBright 110 155 68 16
newfight1 enemyCount 97 174 16 13
after gemFar 568.75 242.375 15 16
box gemNear 530.25 272.125 15 16
fTrial0 fishDock 648 258 48 20
fOpen0 fishSetup 725 24 78 21
fOpen0 fishBegin 865 429 68 19
fOpen2 fishExit 981 34 23 23
fOpen2 fishHook 942 417 26 30
fOpen2 fishBox 816 424 26 23
fOpen2 fishBait 875 417 29 27
fCast3 fishBite 531 130 160 18
fHook0 fishLeft 152 371 50 55
fHook0 fishRight 901 371 50 55
fEnd0 fishDismiss 525 424 114 18
fEnd0 fishCaught 939 427 35 35
fEnd0 fishAlbum 1002 427 30 30
baitPrep prepBait 885 325 19 18
baitSelect baitList 525 155 74 21
baitSelect baitBag 405 234 39 43
baitSelect baitCheck 423 215 17 17
baitNotice baitNoticeLeft 482 237 79 17.5
baitNotice baitNoticeRight 568 237 79 17.5
baitZero baitEmpty 462 266 12 10
baitSelect baitCancel 424 317 40 16
baitSelect baitEquip 626 317 40 16
baitZero baitToShop 626 317 40 16
baitGear gear 107 30 79 21
baitGear gearClose 974 30 22 22
baitUniversal bagCard 192 96 55 55
baitUniversal bagShell 192 149 34 13
baitUniversal bagName 880 96 48 17
baitUniversal bagDetail 813 131 55 55
baitBefore zeroOwned 873 150 30 14
baitAfter oneOwned 873 150 30 14
baitUniversal qtyOne 834 388 21 12
baitUniversal shell 902 388 22 18
baitUniversal costFive 945 388 22 12
baitUniversal buyBait 877 447 42 17
baitReceipt gearReceipt 525 202 56 17
baitReceipt gearDismiss 525 414 113 18
baitSingleNow maxBait 970.375 413.875 20.125 20.125
baitMaxNow qty99 833.0 387.625 21.0 12.25
baitMaxNow cost495 945.0 387.625 28.0 12.25
baitMaxNow sliderEnd 928.375 413.875 19.25 15.75
baitNearMax qty98 833.0 387.625 21.0 12.25
baitNearMax cost490 945.0 387.625 28.0 12.25
"""
with BytesIO() as out:
    for row in regions.strip().splitlines():
        name,key,*pos = row.split()
        x,y,w,h = (round(float(v)*8/7) for v in pos)
        img=pixels(name)
        # 16 x 12 samples with a 3x3 mean for subpixel stability.
        samples=[]
        for j in range(12):
            for i in range(16):
                cx=x+round(((i+.5)/16-.5)*w)
                cy=y+round(((j+.5)/12-.5)*h)
                samples.append(sum(img.getpixel((cx+a,cy+b)) for a in (-1,0,1) for b in (-1,0,1))//9)
        out.write(struct.pack(">H",len(key))+key.encode()+struct.pack(">HHHH",x,y,w,h)+bytes(samples))
    data.write_bytes(out.getvalue())

for source in frames.glob('*.png'):
    if source.stem.endswith('-sm') or Image.open(source).size!=(2800,1260): continue
    source.with_suffix(".gray").write_bytes(pixels(source.stem).tobytes())
    if source.stem in ('activity','active20','claimed','sTasks') or source.stem.startswith(('f','bait')):
        source.with_suffix(".rgb").write_bytes(Image.open(source).convert('RGB').resize((1200,540)).tobytes())

