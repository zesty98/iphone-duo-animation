"""Mesa regression: one GLES context, fresh targets and snapshots.
Run with python3 tools/repeat_surface.py from the Android project root.
This offscreen test does not simulate the Android window compositor."""
from pathlib import Path
exec(Path('tools/render.py').read_text().split('for angle in [0,25')[0].replace('(1080,914)','(144,160)'))
g.glUniform1i(loc('artwork'),3)
def release():
    g.glDeleteTextures(1,np.array([tex],dtype=np.uint32))
    assert eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
    assert eglDestroySurface(display,surf)
release()
count=0
for cycle in range(100):
    for closing in (True,False):
        surf=eglCreatePbufferSurface(display,configs[0],(EGLint*5)(EGL_WIDTH,w,EGL_HEIGHT,h,EGL_NONE))
        assert eglMakeCurrent(display,surf,surf,ctx)
        g.glUseProgram(prog)
        tex=g.glGenTextures(1)
        g.glActiveTexture(g.GL_TEXTURE0)
        g.glBindTexture(target,tex)
        for param,value in [(g.GL_TEXTURE_MIN_FILTER,g.GL_LINEAR_MIPMAP_LINEAR),(g.GL_TEXTURE_MAG_FILTER,g.GL_LINEAR),(g.GL_TEXTURE_WRAP_S,g.GL_CLAMP_TO_EDGE),(g.GL_TEXTURE_WRAP_T,g.GL_CLAMP_TO_EDGE)]:
            g.glTexParameteri(target,param,value)
        shot=np.full((h,w,4),255,np.uint8)
        y,x=np.indices((h,w))
        shot[:,:,0]=30+190*((x//2+y//2)%2)
        shot[:,:,1]=50+cycle
        shot[:,:,2]=210 if closing else 70
        g.glTexImage2D(target,0,g.GL_RGBA8,w,h,0,g.GL_RGBA,g.GL_UNSIGNED_BYTE,shot)
        g.glGenerateMipmap(target)
        angles=[164,141,123,97,73] if closing else [47,60,96,121,142]
        for i,a in enumerate(angles):
            out=draw(a,1,entry=min(1.,(i+1)/3))
            assert eglSwapBuffers(display,surf)
            count+=1
            gain=1. # stationary half remains clear
            assert np.max(np.abs(out[80,120,:3]-shot[80,120,:3]*gain))<2
            if i==2:
                assert out[:,2:12,0].std()<out[:,100:110,0].std()*.3
        release()
print('PASS: 200 EGL targets, 200 distinct shots,',count,'swaps, alternating closing/opening')
