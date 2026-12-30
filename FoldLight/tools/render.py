"""Surfaceless EGL/GLES 3 smoke test and preview. Run from the project root on Mesa."""
import os,sys,subprocess,math
from pathlib import Path
os.environ['PYOPENGL_PLATFORM']='egl'
os.environ.setdefault('EGL_PLATFORM','surfaceless')
from OpenGL.EGL import *
from OpenGL import GLES3 as g
from ctypes import c_int,byref,c_ubyte
import numpy as np
assets=Path('app/src/main/assets')
art='--art' in sys.argv
w,h=(2048,2048) if art else (1080,914)
display=eglGetDisplay(EGL_DEFAULT_DISPLAY)
assert eglInitialize(display,None,None)
attrs=(EGLint*13)(EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,64,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE)
configs=(EGLConfig*1)(); count=EGLint()
assert eglChooseConfig(display,attrs,configs,1,byref(count)) and count.value
surf=eglCreatePbufferSurface(display,configs[0],(EGLint*5)(EGL_WIDTH,w,EGL_HEIGHT,h,EGL_NONE))
ctx=eglCreateContext(display,configs[0],EGL_NO_CONTEXT,(EGLint*3)(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE))
assert eglMakeCurrent(display,surf,surf,ctx)
prog=g.glCreateProgram()
for kind,name in [(g.GL_VERTEX_SHADER,'full.vert'),(g.GL_FRAGMENT_SHADER,'../../../../tools/dunes.frag' if art else 'fold.frag')]:
    s=g.glCreateShader(kind); g.glShaderSource(s,(assets/name).read_text()); g.glCompileShader(s)
    assert g.glGetShaderiv(s,g.GL_COMPILE_STATUS),g.glGetShaderInfoLog(s)
    g.glAttachShader(prog,s)
g.glLinkProgram(prog)
assert g.glGetProgramiv(prog,g.GL_LINK_STATUS),g.glGetProgramInfoLog(prog)
g.glUseProgram(prog); g.glViewport(0,0,w,h)
def loc(name):return g.glGetUniformLocation(prog,name)
def smooth(u):
    x=min(1.,max(0.,u))
    return x*x*(3.-2.*x)
def tilt(deg,view=0):
    if view in (1,3): return 0.
    b=(180.-deg)*(1. if view==2 else .5)
    if view==2 and b>60: b=75.-15.*max(0.,(90.-b)/30.)**2
    return -b*smooth(deg/60.)
def strength(deg,hold=False):
    if deg==0 and not hold: return 0.
    floor=.025 if deg<90 else 0.
    return floor+(.36-floor)*smooth(min(deg,180-deg)/90.)
def focus(a,cover):
    return smooth((a-3)/33) if cover and a<90 else smooth((170-a)/56)
def exposure(a,cover):
    return smooth((a-18)/45) if cover and a<90 else smooth((140-a)/50)
def draw(deg=0,mode=2,rot=0,hold=False,view=3,entry=1.):
    if not art:
        g.glUniform1f(loc('degreesOpen'),deg)
        g.glUniform1i(loc('viewModel'),view)
        g.glUniform1f(loc('imageTilt'),tilt(deg,view)*entry)
        if view==3:
            outer=mode==0 or (mode==2 and deg<90)
            blur=focus(deg,outer)*entry*(2-entry)
        else: blur=strength(deg,hold)*entry
        g.glUniform1f(loc('blurStrength'),blur)
        active=view==3 and not (outer and deg<=3)
        g.glUniform1f(loc('closure'),exposure(deg,outer)*entry*entry if active else 0.)
        g.glUniform1i(loc('mode'),mode)
        g.glUniform1i(loc('rotation'),rot)
    g.glDrawArrays(g.GL_TRIANGLES,0,3)
    a=np.empty((h,w,4),np.uint8)
    g.glReadPixels(0,0,w,h,g.GL_RGBA,g.GL_UNSIGNED_BYTE,a)
    assert g.glGetError()==0
    return a[::-1].copy()
cmd=['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgba','-s',f'{w}x{h}','-r','60','-i','-']
def save(a,path):
    subprocess.run(cmd+['-frames:v','1',str(path)],input=a.tobytes(),check=True)
if art:
    raw=subprocess.check_output(['ffmpeg','-v','error','-i','tools/time.svg','-f','rawvideo','-pix_fmt','rgba','-'])
    assert len(raw)==2048*2048*4
    g.glBindTexture(g.GL_TEXTURE_2D,g.glGenTextures(1))
    g.glTexImage2D(g.GL_TEXTURE_2D,0,g.GL_RGBA,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,raw)
    g.glTexParameteri(g.GL_TEXTURE_2D,g.GL_TEXTURE_MIN_FILTER,g.GL_LINEAR)
    g.glUniform1i(loc('glyph'),0)
    for k,f in enumerate(['dunes','study']):
        g.glUniform1i(loc('showClock'),k)
        subprocess.run(cmd+['-frames:v','1','-c:v','libwebp','-quality','96',str(assets/(f+'.webp'))],input=draw().tobytes(),check=True)
    sys.exit()
data=subprocess.check_output(['ffmpeg','-v','error','-i',str(assets/'study.webp'),'-f','rawvideo','-pix_fmt','rgba','-'])
assert len(data)==2048*2048*4
tex=g.glGenTextures(1)
target=g.GL_TEXTURE_2D
g.glBindTexture(target,tex)
for param,value in [(g.GL_TEXTURE_MIN_FILTER,g.GL_LINEAR_MIPMAP_LINEAR),(g.GL_TEXTURE_MAG_FILTER,g.GL_LINEAR),(g.GL_TEXTURE_WRAP_S,g.GL_CLAMP_TO_EDGE),(g.GL_TEXTURE_WRAP_T,g.GL_CLAMP_TO_EDGE)]:
    g.glTexParameteri(target,param,value)
g.glTexImage2D(target,0,g.GL_RGBA,2048,2048,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,data)
g.glGenerateMipmap(target)
g.glUniform2f(loc('viewport'),w,h)
g.glUniform1i(loc('scene'),0)
g.glUniform1i(loc('artwork'),2)
for angle in [0,25,35,50,62,70,80,90,100,115,125,145,165,180]:
    save(draw(angle),f'frame{angle}.png')
flat=draw(180,1)
closed=draw(0,0)
assert np.std(flat[:,:,:3])>35 and np.std(closed[:,:,:3])>35
assert np.max(np.abs(flat.astype(int)-draw(180,1,2).astype(int)))<3
for rot in range(4):
    for mode in range(2):
        for angle in (0,45,90,135,180):
            assert draw(angle,mode,rot)[:,:,3].min()==255
print('GLES 3 program linked. Checked cover/inner at 5 angles x 4 rotations, endpoint orientation and contrast.')
poses=np.loadtxt(assets/'opening.csv',delimiter=',')
def degrees(t):
    return float(np.interp(t,poses[:,0],poses[:,1]))
# Full 9 second opening for matching decoded timestamps. The loop uses the same
# 2.5x playback rate as the app, including the endpoint holds.
for opt,filename,count in [('--video','FoldLight-v2.mp4',504),('--slow','Opening.mp4',540)]:
    if opt not in sys.argv: continue
    video=subprocess.Popen(cmd+['-c:v','libx264','-threads','4','-pix_fmt','yuv420p','-crf','15','-movflags','+faststart',filename],stdin=subprocess.PIPE)
    for i in range(count):
        t=i/60
        seconds=t if opt=='--slow' else ((t-.3) if t<4.2 else (8.1-t))*2.5
        video.stdin.write(draw(degrees(seconds)).tobytes())
    video.stdin.close()
    assert video.wait()==0
# No alpha leaks and no flash during panel transition. Use the Fold7 panel ratios.
for mode,px,py,angles in [(0,360,840,[0,40,75,90]),(1,756,840,[90,100,120,145,180])]:
    w,h=px,py
    g.glUniform2f(loc('viewport'),w,h)
    g.glViewport(0,0,w,h)
    for angle in angles:
        frame=draw(angle,mode,0)
        assert frame[:,:,3].min()==255 and np.std(frame[:,:,:3])>10
        if '--panels' in sys.argv:
            cmd[cmd.index('-s')+1]=f'{w}x{h}'
            save(frame,f'panel-{mode}-{angle}.png')
print('Checked Fold7 cover and inner aspect ratios.')

# Verify the local capture path against a high-frequency RGBA test signal.
# Row padding matches non-tight ImageReader buffers and must not skew the result.
g.glUniform1i(loc('artwork'),3)
for mode,w,h in [(0,360,840),(1,756,840),(1,840,756)]:
    g.glUniform2f(loc('viewport'),w,h)
    g.glViewport(0,0,w,h)
    pixels=np.zeros((h,w+24,4),dtype=np.uint8)
    y,x=np.indices((h,w))
    src=pixels[:,:w]
    src[:,:,0]=35+185*((x//6+y//6)%2)
    src[:,:,1]=y*254//h
    src[:,:,2]=x*251//w
    src[:,:,3]=255
    g.glPixelStorei(g.GL_UNPACK_ROW_LENGTH,w+24)
    g.glTexImage2D(target,0,g.GL_RGBA8,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,pixels)
    g.glPixelStorei(g.GL_UNPACK_ROW_LENGTH,0)
    g.glGenerateMipmap(target)
    for rotation in range(4):
        for angle in ((0,180) if mode==0 else (170,180)):
            frame=draw(angle,mode,rotation)
            err=np.abs(frame.astype(np.int32)-src)
            assert err.max()<=2, (mode,rotation,angle,err.max())
        entered=draw(90,mode,rotation,entry=0.)
        assert np.max(np.abs(entered.astype(int)-src))<=2
        # Verify sharpness at hinge vs free edge with a padded checkerboard.
        axis=( (x+.5)/w-.5, .5-(y+.5)/h, .5-(x+.5)/w, (y+.5)/h-.5 )[rotation]
        depth=axis+.5 if mode==0 else -2*axis
        outer=(depth>.8)&(depth<.98)
        seam=(depth>=0)&(depth<.012)
        for deg in [30,90,128,151,170,128]:
            a=draw(deg,mode,rotation)
            assert a[:,:,3].min()==255
            if mode==1:
                gain=1.
                assert np.abs(a[axis>=0,:3].astype(float)-gain*src[axis>=0,:3]).max()<=2
            if deg==90:
                assert a[:,:,0][outer].std()<12
                assert a[:,:,0][seam].std()>60
                assert a[:,:,1+rotation%2][outer].std()>5
            if deg==170: assert np.abs(a.astype(int)-src).max()<=2
            if deg==128: assert np.array_equal(a,draw(deg,mode,rotation))
        # Contrast after normalizing for local shade.
        def edgeProfile(angle):
            red=draw(angle,mode,rotation)[:,:,0].astype(float)
            return [red[abs(depth-d)<.04].std()/red[abs(depth-d)<.04].mean() for d in [.12,.52,.93]]
        if mode==1:
            early,late=edgeProfile(151),edgeProfile(96)
            assert early[0]>.62 and early[1]>.54 and early[2]<.35,early
            assert late[0]<early[0] and late[1]<.15 and late[2]<.10,late
        for view in (0,1,2):
            for deg in (30,60,90,135):
                actual=draw(deg,mode,rotation,view=view)
                assert actual[:,:,3].min()==255
                # Sample projected screen coordinates from independent color ramps.
                b=math.radians(-tilt(deg,view)) if mode==1 else 0.
                for r in (.12,.3,.495,.505,.7,.88):
                    for c in (.12,.3,.495,.505,.7,.88):
                        j,i=int(h*r),int(w*c)
                        u,v=(i+.5)/w-.5,(j+.5)/h-.5
                        axis=(u,-v,-u,v)[rotation]
                        active=view==0 or (view==2 and axis<0)
                        k=(5-math.sin(b))/(5-(abs(axis)*2*math.sin(b) if active else 0.))
                        if active:
                            if rotation%2: v*=math.cos(b)
                            else: u*=math.cos(b)
                        expect=np.array([(.5+k*v)*254,(.5+k*u)*251])
                        assert abs(actual[j,i,1:3]-expect).max()<2.6,(view,deg,rotation,expect,actual[j,i,1:3])
        for view in (0,1):
            def contrast(a):
                red=draw(a,mode,rotation,True,view)[:,:,0].astype(float)
                return min(half.std() for half in np.array_split(red,2,axis=1-rotation%2))
            low=[contrast(a) for a in (0,1,5,10)]
            mid=contrast(90)
            assert min(low)>65 and mid<30,(view,low,mid)
        print("PASS",mode,w,h,rotation,"4 views, checker contrast 0/1/5/10 and 90",np.round(low,2),round(mid,2))
print("GLES projection, initial frame, endpoints, padded RGBA and mild near-close blur passed")

# A neutral source isolates light from defocus and panel geometry.
g.glTexImage2D(target,0,g.GL_RGBA,256,256,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,bytes([220,220,220,255])*256**2)
g.glGenerateMipmap(target)
poses=[180,170,165,150,135,110,90,75,60,30,10,1,0]
y,x=np.indices((h,w))
for rot in range(4):
    axis=((x+.5)/w-.5,.5-(y+.5)/h,.5-(x+.5)/w,(y+.5)/h-.5)[rot]
    for mode in (0,1):
        d=np.clip(axis+.5 if mode==0 else -2*axis,0.,1.)
        levels=[]
        for a in poses+[52,42,15,3]:
            v=draw(a,mode,rot)[:,:,0].astype(int)
            blur=focus(a,mode==0)
            reach=exposure(a,mode==0)
            front=.96-.915*blur
            def ramp(v):
                u=np.clip(v,0.,1.)
                return u*u*(3.-2.*u)
            amount=blur*ramp((d-front+.19)/.38)*ramp((d-.012)/.103)*(.64+.36*d)
            expected=220*(1.-.92*reach*ramp(amount/.85))
            assert np.abs(v-expected).max()<=1.1,(rot,mode,a,v.min(),expected.min())
            assert (v[amount==0]==220).all()
            if mode==1: assert (v[axis>=0]==220).all()
            if a==90: assert 17<=v.min()<=19 and v.max()==220
            levels.append(v.min())
        assert np.array_equal(draw(90,mode,rot),draw(90,mode,rot))
        if mode==1:
            assert all(x>=y for x,y in zip(levels[:12],levels[1:13]))
            assert levels[4]>levels[5]>levels[6]==levels[8]==levels[9]==levels[12]==18
        else:
            assert levels[6]<levels[8]<levels[9]<levels[11]==220
        print('Light along moving edge and fixed half',rot,mode,levels)
# Render a registration target. The red and green ramps encode X/Y and
# blue is a reference white to remove angle-dependent shading. A symmetric
# filter preserves linear ramps where its support is away from the rim.
w=h=256
g.glViewport(0,0,w,h)
g.glUniform2f(loc('viewport'),w,h)
y,x=np.indices((h,w))
ref=np.full((h,w,4),255,np.uint8)
ref[:,:,0]=x
ref[:,:,1]=y
g.glTexImage2D(target,0,g.GL_RGBA8,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,ref)
g.glGenerateMipmap(target)
for mode in (1,0):
    for rot in range(4):
        peak=0.
        for a in (180,150,128,90,60,25,90,155,180):
            ramp=draw(a,mode,rot).astype(float)
            
            # Bound the RGB8 residual after applying the same measured exposure.
            # Dividing by 8% light magnifies a single quantization step 12.5x.
            residual=abs(ramp[:,:,:2]-ref[:,:,:2]*ramp[:,:,2:3]/255.)
            peak=max(peak,residual[36:-36,36:-36].max())
        print('XY registration',mode,rot,round(peak,2),'max ramp levels')
        assert peak<3.,(mode,rot,peak)
# Measure the centers of separated rows at 20 and 80 percent height.
# Transpose/flip the target together with the screen on rotation.
w=h=512
g.glViewport(0,0,w,h)
g.glUniform2f(loc('viewport'),w,h)
targetRows=np.zeros((h,w,4),np.uint8)
targetRows[:,:,3]=255
for r in (102,409): targetRows[r-11:r+12,:,:3]=255
for mode in (1,0):
    for rot in range(4):
        # Rotation 1 moves the physical left leaf to the bottom.
        bitmap=np.ascontiguousarray(np.rot90(targetRows,rot))
        g.glTexImage2D(target,0,g.GL_RGBA8,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,bitmap)
        g.glGenerateMipmap(target)
        peak=0.
        for deg in (180,148,122,90,55,20,120,180):
            raster=np.rot90(draw(deg,mode,rot)[:,:,0],-rot)
            for col in ([32,64,108,188,350] if mode else [70,280,392,440,475]):
                for r in (102,409):
                    rows=np.arange(r-94,r+95)
                    peak=max(peak,abs(np.average(rows,weights=raster[rows,col].astype(float))-r))
        print('Row center',mode,rot,round(peak,3),'px')
        assert peak<1.5,(mode,rot,peak)
