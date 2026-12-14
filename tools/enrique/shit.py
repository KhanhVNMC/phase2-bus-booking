from pathlib import Path
from PIL import Image

here = Path(__file__).resolve().parent
paths = sorted(here.glob("enrique_pay_*.png"))
im = [Image.open(p).convert("RGB") for p in paths]
print({i.size for i in im})
im = [i.resize(im[0].size) for i in im]
fr, du = [], []
for k, a in enumerate(im):
    b = im[(k + 1) % len(im)]
    fr.append(a)
    du.append(100)
    for t in (0.25, 0.5, 0.75):
        fr.append(Image.blend(a, b, t))
        du.append(50)
sheet = Image.new("RGB", (im[0].width * len(im), im[0].height))
for k, a in enumerate(im):
    sheet.paste(a, (k * a.width, 0))
pal = sheet.quantize(256)
q = [f.quantize(palette=pal, dither=Image.Dither.NONE) for f in fr]
out = here / "enrique_branding.gif"
q[0].save(out, save_all=True, append_images=q[1:], duration=du, loop=0, optimize=False)
g = Image.open(out)
t = 0
for n in range(g.n_frames):
    g.seek(n)
    t += g.info["duration"]
