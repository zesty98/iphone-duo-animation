#version 300 es
precision highp float;
precision highp sampler2D;
in vec2 uv;
out vec4 frag;
uniform sampler2D scene;
uniform sampler2D soft0,soft1,soft2,soft3,soft4,soft5;
uniform int useLevels;
uniform vec2 viewport;
uniform float degreesOpen;
uniform float blurStrength;
uniform float closure;
uniform float imageTilt;
uniform int viewModel;
uniform int mode;      // 0 cover, 1 inner, 2 studio preview
uniform int rotation;
uniform int artwork;   // 0 custom, 1 dunes, 2 illustrated clock study, 3 screen snapshot
const float eye=4.04;
const float pi=3.14159265;
vec2 toBook(vec2 p) {
    if(rotation==1) return vec2(p.y,-p.x);
    if(rotation==2) return -p;
    if(rotation==3) return vec2(-p.y,p.x);
    return p;
}
vec2 toScreen(vec2 p) {
    if(rotation==1) return vec2(-p.y,p.x);
    if(rotation==2) return -p;
    if(rotation==3) return vec2(p.y,-p.x);
    return p;
}
float box(vec2 p,vec2 b,float r){
    vec2 q=abs(p)-b+r;
    return length(max(q,vec2(0)))+min(max(q.x,q.y),0.)-r;
}
// Read the same prefiltered scene at all angles. The 3x3 tent blends
// across texel boundaries even when the displayed footprint is very large.
vec3 frost(vec2 st, float sigma) {
    if(sigma<.3) return textureLod(scene,st,0.).rgb;
    vec2 stepUV=1.15*sigma/vec2(textureSize(scene,0));
    float level=log2(max(1.,sigma*.72));
    vec3 total=vec3(0);
    for(int i=-1;i<=1;++i)
        for(int j=-1;j<=1;++j){
            float w=float((2-abs(i))*(2-abs(j)));
            total+=w*textureLod(scene,st+vec2(i,j)*stepUV,level).rgb;
        }
    return total/16.;
}
// Capture levels contain filtered colors, not raw coarse mip texels.
// Both samples always share the same screen coordinate, including reversals.
vec3 filteredCapture(vec2 st,float sigma) {
    if (sigma<=0.) return textureLod(scene,st,0.).rgb;
    if (sigma<1.) return mix(textureLod(scene,st,0.).rgb,textureLod(soft0,st,0.).rgb,smoothstep(0.,1.,sigma));
    if (sigma<4.8) return mix(textureLod(soft0,st,0.).rgb,textureLod(soft1,st,0.).rgb,smoothstep(1.,4.8,sigma));
    if (sigma<11.) return mix(textureLod(soft1,st,0.).rgb,textureLod(soft2,st,0.).rgb,smoothstep(4.8,11.,sigma));
    if (sigma<18.) return mix(textureLod(soft2,st,0.).rgb,textureLod(soft3,st,0.).rgb,smoothstep(11.,18.,sigma));
    if (sigma<33.) return mix(textureLod(soft3,st,0.).rgb,textureLod(soft4,st,0.).rgb,smoothstep(18.,33.,sigma));
    return mix(textureLod(soft4,st,0.).rgb,textureLod(soft5,st,0.).rgb,smoothstep(33.,55.,sigma));
}
vec3 softSample(vec2 st,float sigma) {
    if (useLevels==1) return filteredCapture(st,sigma);
    if(sigma<=0.) return textureLod(scene,st,0.).rgb;
    if(sigma>=1.) return frost(st,sigma);
    return mix(textureLod(scene,st,0.).rgb,frost(st,1.),smoothstep(0.,1.,sigma));
}
float disk(vec2 p,float r,float a) { return 1.-smoothstep(r-a,r+a,length(p)); }
// Small fixed glyphs on the source plane, kept independent of the moving bezel.
vec3 marks(vec3 c,vec2 q,float center,float hh,float sigma){
    float a=.002+sigma*.86;
    float k=1./(1.+pow(sigma*75.,2.));
    vec2 p=vec2(q.x-.876,q.y+.565*hh/.70);
    vec2 u=p-vec2(0,.132*hh/.70);
    float halo=disk(p,.046,a)+disk(u,.046,a);
    c=mix(c,mix(vec3(.107),vec3(1),smoothstep(.22,.4,center)),halo*.32*k);
    float camera=1.-smoothstep(-a,a,box(p,vec2(.022,.014),.004));
    camera+=disk(p-vec2(0,.013),.007,a)-disk(p,.009,a);
    float lamp=1.-smoothstep(-a,a,box(u,vec2(.006,.019),.003));
    lamp+=1.-smoothstep(-a,a,box(u-vec2(0,.014),vec2(.010,.007),.002));
    vec2 top=q-vec2(.872,hh*.84);
    float wifi=disk(top,.004,a);
    for(int i=1;i<=2;i++){
        float r=float(i)*.011;
        if(top.y>abs(top.x)*.7) wifi+=1.-smoothstep(.001,.001+a,abs(length(top)-r));
    }
    wifi+=.65*(1.-smoothstep(.001,.001+a,abs(length(top)-.038)));
    float home=1.-smoothstep(-a,a,box(q-vec2(center, -hh*.942),vec2(.266-center*.23,.0045),.004));
    return mix(c,vec3(1.),clamp(home+wifi+camera+lamp,0.,1.)*k*.94);
}
// Normalized book space. On the inside only the left leaf moves.
// The cover is the opposite face of that leaf and starts at the left hinge.
// x is the apparent position on the screen, never the camera projection.
float leafDistance(vec2 p,bool cover) {
    return clamp(cover ? p.x+.5 : -2.*p.x,0.,1.);
}
float defocus(float d) {
    // Only focus controls the moving boundary. Never use exposure to
    // displace the front, even on the first frame after a panel switch.
    float front=.96-.915*blurStrength;
    float area=smoothstep(front-.19,front+.19,d)*smoothstep(.012,.115,d);
    return blurStrength*area*(.64+.36*d);
}
float leafLight(float localBlur) {
    return 1.-.92*closure*smoothstep(0.,.85,localBlur);
}
// A single virtual plane at z=0. P is on the glass. Its eye ray intersects
// the plane at Q. The stationary half uses Q directly, with no defocus.
vec3 shade(vec2 q,float d,float hh,float t,bool moving,bool cover) {
    float s=max(sin(t),0.);
    float co=cos(t);
    float hand=1.-smoothstep(1.03,1.56,t);
    float center=.44*hand;
    float z=s*d;
    float blur=moving?.068*z*d*d:0.;
    vec2 size=vec2(textureSize(scene,0));
    vec2 coord;
    if(artwork>0){
        // Keep the time readable even on the tall Fold cover. Below the
        // skyline the left slope moves into view, with no duplicate ridge.
        vec2 rel=toScreen(vec2(q.x-center,q.y));
        vec2 span=abs(toScreen(vec2(1.,hh)));
        float clockScale=min(.96,.70/span.y);
        float ground=1.-smoothstep(-.31,.155,rel.y/span.y);
        float x=rel.x*clockScale-.27*hand*ground;
        float y=rel.y/span.y*.68;
        coord=.5+.5*vec2(x,-y);
    }else{
        vec2 rel=toScreen(vec2(q.x-center,q.y));
        float fit=max(1.,hh)*(.998-.052*hand);
        coord=.5+rel*vec2(1,-1)*min(size.x,size.y)/size/(2.*fit);
    }
    bool inner=mode!=2 || viewModel==3;
    float localBlur=viewModel==3 ? defocus(d) : 0.;
    if(inner) blur=viewModel==3 ? (cover?.030:.018)*localBlur : .012*blurStrength;
    vec3 c=inner ? softSample(coord,blur*min(size.x,size.y)) : frost(coord,blur*min(size.x,size.y));
    if(artwork==2 && (rotation==0||rotation==2)) c=marks(c,toScreen(q),rotation==0?center:-center,hh,blur);
    if(inner && viewModel==3) return c*leafLight(localBlur);
    float reveal=smoothstep(.70,3.12,t);
    float fixedLight=.207+.793*reveal;
    float gain=cover ? 1.-.20*s*s : fixedLight;
    if(moving && !cover) {
        float shadow=pow(clamp(d,0.,1.),1.6)*s;
        gain*=1.-.79*shadow;
    }
    // The moving leaf projects beyond the physical image at its top and bottom.
    // Those parts are black glass, not stretched samples from the sky and sand.
    float outside=abs(q.y)/hh;
    float mask=1.-smoothstep(.993-.42*blur,1.002+.90*blur,outside);
    float glass=moving?mix(1.,mask,smoothstep(.0,.2,s)):1.;
    return mix(vec3(.009,.011,.014),c*gain,glass);
}
vec3 studioSample(vec2 xy,float d,float y,float hh,float t,bool moving,bool front){
    if(viewModel!=3) return shade(xy,d,hh,t,moving,front);
    vec2 p=vec2(front ? d-.5 : (moving ? -.5*d : .5*d),y/(2.*hh));
    float depth=leafDistance(p,front);
    // The studio camera already projected the physical glass once.
    vec2 pos=vec2(front ? d : (moving ? -d : d),y);
    return shade(pos,depth,hh,front?0.:pi,false,front);
}
// The rail is real projected thickness. It remains visible edge-on.
vec3 steel(float f, float h){
    float g=.18+.62*smoothstep(.015,.14,f)-.41*smoothstep(.74,.98,f);
    g+=.28*exp(-pow(abs(f-.16)*18.,2.))+.11*cos(4.*h);
    g*=.15+.85*(1.-smoothstep(.85,.99,h));
    g+=.53*exp(-pow(abs(h-.934)*180.,2.));
    g+=.33*exp(-pow(abs(h-.73)*108.,2.));
    return vec3(1.,.987,.965)*g;
}
// Project panel points onto one virtual plane. Eye distance in panel
// half-spans. The same fit on both sides guarantees continuity at x=0.
vec2 corrected(vec2 p) {
    if(mode!=1 || viewModel==1) return p;
    float b=radians(abs(imageTilt));
    float sn=sin(b);
    bool tilted=viewModel==0 || p.x<0.;
    float d=tilted ? 2.*abs(p.x) : 0.;
    float fit=(5.-sn)/(5.-d*sn);
    return vec2(p.x*(tilted ? cos(b) : 1.),p.y)*fit;
}
vec3 projectedScreen(){
    vec2 p=toBook(uv-.5);
    if(viewModel==3) {
        bool cover=mode==0;
        float d=leafDistance(p,cover);
        // Keep the sampling center in display space, independent of hinge,
        // rotation and blur radius. Book space only drives the masks.
        vec2 st=vec2(uv.x,1.-uv.y);
        vec2 tex=abs(toBook(vec2(textureSize(scene,0))));
        float span=tex.x*(cover ? 1. : .5);
        float localBlur=defocus(d);
        float sigma=span*.046*localBlur;
        return softSample(st,sigma)*leafLight(localBlur);
    }
    vec2 q=corrected(p);
    vec2 st=.5+toScreen(q)*vec2(1.,-1.);
    vec2 size=vec2(textureSize(scene,0));
    float sigma=max(800.,min(size.x,size.y))*.012*blurStrength;
    return softSample(st,sigma);
}
void main(){
    float t=radians(clamp(degreesOpen,0.,180.));
    if(artwork==3){
        frag=vec4(projectedScreen(),1.);
        return;
    }
    float ca=cos(t), sa=max(sin(t),0.);
    float cx=(ca>0. ? .59 : .46)*ca;
    if(mode!=2){
        vec2 p=toBook(uv-.5);
        vec2 dims=abs(toBook(viewport));
        bool cover=mode==0;
        float hh=dims.y/dims.x*(cover?.5:1.);
        // Use one consistent correction on the inner wallpaper and local image.
        float d=leafDistance(p,cover);
        vec2 q=viewModel==3 ? p : corrected(p);
        vec2 xy=vec2(cover?q.x+.5:q.x*2.,q.y*2.*hh);
        frag=vec4(shade(xy,viewModel==3 ? d : abs(xy.x),hh,cover?0.:pi,false,cover),1.);
        return;
    }
    // Studio camera and casing. All three modes use exactly the same shade().
    float hh=.696;
    float scale=min(viewport.x/2.433,viewport.y/2.06);
    vec2 xy=(uv-.5)*viewport/scale;
    xy+=vec2(.506-.454*t/pi,.009);
    float aa=.75/scale;
    float edge=(eye*ca-cx*sa)/(eye-sa);
    float tip=hh*eye/(eye-sa);
    float rail=.051*sa+.004;
    bool front=ca>=0.;
    vec3 c=vec3(1.);
    // Back chassis and stationary inner display
    float back=box(xy-vec2(.50,0),vec2(.50,hh),xy.x>.5?.15:.008);
    if(back<aa){
        float bd=xy.x<.5 ? abs(xy.y)-hh : back;
        vec3 bezel=mix(vec3(.013,.016,.020),vec3(.32),smoothstep(-.012,-.003,bd));
        vec3 col=studioSample(xy,clamp(xy.x,0.,1.),xy.y,hh,t,false,false);
        c=mix(mix(col,bezel,smoothstep(-.031-aa,-.031+aa,bd)),c,smoothstep(-aa,aa,back));
    }
    // Wrap the rail behind the rounded face, following both corner arcs.
    float ay=abs(xy.y);
    float h=ay/tip;
    float U=ay*sa/eye;
    float B=ay-(hh-.151)-.849*U;
    float disc=.151*.151*(1.+U*U)-B*B;
    float tipD= B<=0.?1.:min(1.,.849+(B*U+sqrt(max(0.,disc)))/(1.+U*U));
    float actualEdge=tipD*(eye*ca-cx*sa)/(eye-sa*tipD);
    float extent=clamp(abs(edge)/.12,0.,1.);
    float x0=actualEdge-rail*mix(.5,front?.12:.88,extent);
    float f=(xy.x-x0)/rail;
    float aaMetal=aa/max(rail,.0001);
    float capH=(hh-.151+.151*sqrt(1.+U*U))/(1.-.849*sa/eye);
    if(ay<capH+aa && sa>.003 && f>=-1. && f<=2.){
        float v=front?f:1.-f;
        vec3 metal=steel(clamp(v,0.,1.),h);
        metal*=.32+.68*(1.-smoothstep(.94,1.,h));
        float alpha=(1.-smoothstep(1.-aaMetal,1.+aaMetal,v))*smoothstep(-.25-aaMetal,-.25+aaMetal,v);
        c=mix(c,metal,alpha*(1.-smoothstep(capH-aa,capH+aa,ay)));
    }
    // Inverse perspective intersection with moving plane; no division at 90°.
    float den=eye*ca+(xy.x-cx)*sa;
    if(abs(den)>.00001 && abs(ca)>.00002){
        float d=xy.x*eye/den;
        float y=xy.y*(1.-sa*d/eye);
        if(d>=0. && d<=1.001 && abs(y)<=hh+aa){
            float r=d>.5?.151:.009;
            float bd=box(vec2(d-.5,y),vec2(.50,hh),r);
            float dist=(!front && d<.45)?abs(y)-hh:bd;
            vec3 col=studioSample(xy,d,y,hh,t,true,front);
            if(front) col*=mix(.015,1.,smoothstep(.036,.039,length(vec2(d-.87,y-hh+.124))));
            float spec=.12+.60*pow(abs(cos(3.8*y+1.6*t)),8.);
            vec3 rim=mix(vec3(.013),vec3(spec),smoothstep(-.018,-.007,dist));
            rim=mix(rim,vec3(.025),smoothstep(-.006,.0,dist));
            float bevel=front&&d<.45?.019:.031;
            float coverage=(1.-smoothstep(-aa,aa,bd))*smoothstep(0.,.027,abs(edge));
            c=mix(c,mix(col,rim,smoothstep(-bevel-aa,-bevel+aa,dist)),coverage);
        }
    }
    if(!front && edge<-.06 && abs(xy.x)<.012 && ay<hh-.035){
        vec3 a=studioSample(xy,0.,xy.y,hh,t,false,false);
        c=a*(1.-.065*sa*exp(-abs(xy.x)*140.));
    }
    frag=vec4(c,1.);
}
