# Generates app/src/main/res/drawable-nodpi/skybox_space.jpg (4096x2048 equirect starfield).
# Usage: python3 tools/make_skybox.py app/src/main/res/drawable-nodpi/skybox_space.jpg   (needs numpy + Pillow)
import numpy as np, sys
from PIL import Image, ImageFilter
W, H = 4096, 2048
rng = np.random.default_rng(7)
# direction per pixel (equirect): lon in [-pi,pi), lat in [pi/2,-pi/2]
lon = (np.arange(W) + 0.5) / W * 2*np.pi - np.pi
lat = np.pi/2 - (np.arange(H) + 0.5) / H * np.pi
LON, LAT = np.meshgrid(lon, lat)
X = np.cos(LAT)*np.sin(LON); Y = np.sin(LAT); Z = np.cos(LAT)*np.cos(LON)
del LON, LAT

def value_noise(x, y, z, freq, seed):
    g = np.random.default_rng(seed).random((64,64,64)).astype(np.float32)
    x = (x+2)*freq; y = (y+2)*freq; z = (z+2)*freq
    xi = np.floor(x).astype(np.int32); yi = np.floor(y).astype(np.int32); zi = np.floor(z).astype(np.int32)
    xf = x-xi; yf = y-yi; zf = z-zi
    s = lambda t: t*t*(3-2*t)
    xf, yf, zf = s(xf), s(yf), s(zf)
    def G(a,b,c): return g[(xi+a)%64,(yi+b)%64,(zi+c)%64]
    c00 = G(0,0,0)*(1-xf)+G(1,0,0)*xf; c10 = G(0,1,0)*(1-xf)+G(1,1,0)*xf
    c01 = G(0,0,1)*(1-xf)+G(1,0,1)*xf; c11 = G(0,1,1)*(1-xf)+G(1,1,1)*xf
    c0 = c00*(1-yf)+c10*yf; c1 = c01*(1-yf)+c11*yf
    return c0*(1-zf)+c1*zf

def fbm(seed, base, octaves=5):
    tot = np.zeros_like(X, dtype=np.float32); amp = 1.0; norm = 0
    for o in range(octaves):
        tot += amp*value_noise(X, Y, Z, base*2**o, seed+o); norm += amp; amp *= 0.5
    return tot/norm

# Galactic band: tilted great circle
n = np.array([0.35, 0.85, 0.4]); n /= np.linalg.norm(n)
band = np.exp(-((X*n[0]+Y*n[1]+Z*n[2])/0.22)**2)
neb1 = np.clip((fbm(1, 1.5)-0.45)*2.2, 0, 1)**2
neb2 = np.clip((fbm(11, 2.5)-0.5)*2.5, 0, 1)**2
img = np.zeros((H, W, 3), np.float32)
img += 0.004  # base
img[...,2] += 0.008
dust = np.clip((fbm(21, 3.0)-0.35)*1.6, 0, 1)
glow = band*dust
img += (glow*0.10)[...,None]*np.array([0.9, 0.85, 1.0])
img += (np.maximum(band,0.25)*neb1*0.55)[...,None]*np.array([0.55, 0.18, 0.75])
img += (np.maximum(band,0.15)*neb2*0.45)[...,None]*np.array([0.10, 0.40, 0.85])
dark = np.clip((fbm(31, 4.0)-0.5)*3, 0, 1)
img *= (1-0.6*band*dark)[...,None]

# Stars sampled uniformly on the sphere, extra density in the band
def add_stars(count, bright, size_px, in_band):
    v = rng.normal(size=(count*4 if in_band else count, 3)); v /= np.linalg.norm(v, axis=1)[:,None]
    if in_band:
        keep = rng.random(len(v)) < np.exp(-((v@n)/0.18)**2); v = v[keep][:count]
    sl = np.arcsin(v[:,1]); so = np.arctan2(v[:,0], v[:,2])
    px = ((so+np.pi)/(2*np.pi)*W).astype(int) % W; py = np.clip(((np.pi/2-sl)/np.pi*H).astype(int), 0, H-1)
    temp = rng.random(len(v))
    col = np.stack([0.8+0.2*temp, 0.85+0.1*rng.random(len(v)), 1.0-0.3*temp], 1)
    b = bright*rng.random(len(v))**3
    # stretch horizontally near poles so stars stay round in the headset
    for k in range(len(v)):
        ry = size_px / 2.0
        rx = ry / max(np.cos(sl[k]), 0.05)
        iy, ix = int(np.ceil(ry)), int(np.ceil(rx))
        for dy in range(-iy, iy + 1):
            for dx in range(-ix, ix + 1):
                d2 = (dx / max(rx, 0.5))**2 + (dy / max(ry, 0.5))**2
                if d2 > 1.0: continue
                img[np.clip(py[k] + dy, 0, H - 1), (px[k] + dx) % W] += col[k] * b[k] * (1 - 0.7 * d2)
add_stars(30000, 1.6, 1, False)
add_stars(30000, 1.1, 1, True)
add_stars(600, 4.0, 3, False)

out = np.clip(img, 0, 1)**(1/1.8)
im = Image.fromarray((out*255).astype(np.uint8))
im = im.filter(ImageFilter.GaussianBlur(0.5))
im.save(sys.argv[1], quality=90, optimize=True)
print("ok")
