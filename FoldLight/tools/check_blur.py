"""Mesa smoke test for the six actual Kotlin-filtered levels.
From project root, run with python3 tools/check_blur.py WIDTH HEIGHT original.rgba LEVEL_DIR.
Run tools/FilterProbe.java to populate LEVEL_DIR. Requires opaque RGBA input.
"""
from pathlib import Path
import sys
width,height=int(sys.argv[1]),int(sys.argv[2])
directory=Path(sys.argv[4])
fixture=Path(sys.argv[3])
exec(Path('tools/render.py').read_text().split('for angle in [0,25')[0].replace('(1080,914)',str((width,height))))
mode=0 if min(w,h)/max(w,h)<.65 else 1
g.glUniform1i(loc('artwork'),3)
src=fixture.read_bytes()
g.glTexImage2D(target,0,g.GL_RGBA8,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,src)
g.glGenerateMipmap(target)
base=draw(180,mode)
assert np.abs(base.astype(int)-np.frombuffer(src,np.uint8).reshape(h,w,4)).max()<=1
old=draw(90,mode)
old.tofile(directory/'previous.rgba')
textures=g.glGenTextures(6)
ww,hh=w,h
for i,t in enumerate(textures):
    if i<3: ww,hh=(ww+1)//2,(hh+1)//2
    level=(directory/('level%d.rgba'%i)).read_bytes()
    assert len(level)==ww*hh*4
    g.glActiveTexture(g.GL_TEXTURE0+1+i)
    g.glBindTexture(target,t)
    for param,value in [(g.GL_TEXTURE_MIN_FILTER,g.GL_LINEAR),(g.GL_TEXTURE_MAG_FILTER,g.GL_LINEAR),(g.GL_TEXTURE_WRAP_S,g.GL_CLAMP_TO_EDGE),(g.GL_TEXTURE_WRAP_T,g.GL_CLAMP_TO_EDGE)]:
        g.glTexParameteri(target,param,value)
    g.glTexImage2D(target,0,g.GL_RGBA8,ww,hh,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,level)
    g.glUniform1i(loc('soft%d'%i),i+1)
g.glActiveTexture(g.GL_TEXTURE0)
g.glTexParameteri(target,g.GL_TEXTURE_MIN_FILTER,g.GL_LINEAR)
g.glUniform1i(loc('useLevels'),1)
new=draw(90,mode)
new.tofile(directory/'updated.rgba')
assert (new[:,:,3]==255).all()
assert np.array_equal(base,draw(180,mode))
if mode==1: assert np.array_equal(base[:,w//2:],new[:,w//2:])
else: assert np.array_equal(base[:,:w//100],new[:,:w//100])
for a in (0,15,30,45,60,90,135,160,180):
    draw(a,mode).tofile(directory/('frame%d.rgba'%a))
y,x=np.indices((h,w))
for rot in range(4):
    before=draw(95,mode,rot)
    axis=((x+.5)/w-.5,.5-(y+.5)/h,.5-(x+.5)/w,(y+.5)/h-.5)[rot]
    d=np.clip(axis+.5 if mode==0 else -2*axis,0.,1.)
    for deg in (3,75,90,145,170):
        out=draw(deg,mode,rot)
        assert out[:,:,3].min()==255
        blur=focus(deg,mode==0)
        clear=(d<=.012) | (d <= .77-.915*blur-.0001) | (blur==0)
        assert np.array_equal(out[clear],base[clear]),(mode,rot,deg)
    assert np.array_equal(before,draw(95,mode,rot))
# Mean discrete curvature along the rim, normalized for the same lighting.
region=slice(int(.90*w),None) if mode==0 else slice(0,int(.06*w))
for label,arr in [('old',old),('new',new)]:
    rim=arr[:,region,:3].astype(float).mean(axis=2)
    s=np.diff(rim,axis=0)
    print(label,'rms gradient',round(float(np.sqrt((s**2).mean())),4),
          'peak change over 4 pixels',round(float(np.abs(rim[4:]-rim[:-4]).max()),3))
print('PASS',w,h,'six texture levels, four rotations, repeated angle, original at 180 degrees')
