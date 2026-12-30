#version 300 es
// Original procedural print. Evaluated offline once for the bundled texture.
precision highp float;
in vec2 uv;
out vec4 frag;
float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(.1031,.11369,.13787));
    q += dot(q,q.yzx+19.19);
    return fract((q.x+q.y)*q.z);
}
float noise(vec2 p) {
    vec2 i=floor(p), a=fract(p);
    a=a*a*(3.-2.*a);
    return mix(mix(hash(i),hash(i+vec2(1,0)),a.x),
               mix(hash(i+vec2(0,1)),hash(i+1.),a.x),a.y);
}
float fbm(vec2 p) {
    float r=0., a=.52;
    for(int i=0;i<7;i++) {r+=a*noise(p);p=p*2.06+vec2(10,7);a*=.49;}
    return r;
}
uniform highp sampler2D glyph;
uniform bool showClock;
float rock(vec2 p){
    float sum=0., amp=.49;
    for(int i=0;i<8;i++){
        float n=abs(noise(p)*2.-1.);
        sum+=amp*(1.-n);
        p=mat2(1.65,-1.13,1.13,1.65)*p+6.71;
        amp*=.54;
    }
    return sum;
}
void main(){
    vec2 p=(vec2(uv.x,1.-uv.y)-.5)*vec2(1.,1.414)+.5;
    float x=p.x,y=p.y;
    float grit=hash(gl_FragCoord.xy)-.5;
    float haze=fbm(p*vec2(6.,12.))-.5;
    vec3 c=mix(vec3(.535,.674,.793),vec3(.977,.891,.754),smoothstep(-.13,.47,y-.06*x+haze*.048));
    c+=.036*haze-.04*(1.-smoothstep(.0,.45,x));
    if(showClock) {
        float text=texture(glyph,vec2(uv.x,1.-uv.y)).a;
        c=mix(c,min(vec3(1.),c*.54+vec3(.58)),text*.92);
    }
    // Distant saddles and successive eroded ridgelines.
    for(int i=0;i<6;i++){
        float k=float(i);
        float center=.63-.083*k+.19*sin(3.6*k);
        float h=.424+.031*k+(.163+.18*k)*pow(abs(x-center),1.47);
        h+=.078*(fbm(vec2(x*8.+13.*k,2.52*k))-.5);
        h+=.035*(rock(vec2(x*24.,k*10.))-.62);
        h-=.016*exp(-22.*abs(x-.21));
        float rise=y-h;
        if(rise<0.) continue;
        float slant=(x-center)*1.8;
        vec2 q=vec2(x+rise*slant*.27+.015*fbm(p*24.),y*.54);
        float ridged=rock(q*vec2(49.,32.)+k*15.);
        float ravine=rock(q*vec2(14.,16.)+k*13.);
        float strata=fbm(q*vec2(97.,27.)+ridged*1.2);
        float relief=pow(max(0.,ridged-.25),2.)*(.12+.25*ravine)*smoothstep(.24,.72,strata);
        float sunlight=.37*relief+.07*(ravine-.6)+.045*(strata-.45);
        vec3 base=mix(vec3(.575,.5,.44),vec3(.099,.081,.079),1.-pow(1.-k*.2,2.));
        c=base+sunlight+vec3(.086,.075,.064)*exp(-rise*16.)-.053*smoothstep(.0,.17,rise);
        c+=.077*smoothstep(.18,.65,x)*exp(-k*.65);
    }
    float rear=.697-.12*pow(abs((x-.53)*2.),1.77)+.008*sin(13.*x);
    if(y>=rear){
        float v=y-rear;
        c=mix(vec3(.565,.478,.409),vec3(.982,.89,.754),smoothstep(.03,.95,x));
        c-=.192*(1.-exp(-v*27.));
        c+=.059*exp(-v*250.);
    }
    float crest=.749-.208*pow(abs((x-.525)*1.98),1.42)+.008*sin(9.*x+.8);
    if(y>=crest){
        float v=y-crest;
        float west=.27+.408*smoothstep(.03,.55,x+.25*v);
        float light=west+.182*exp(-pow(abs(x-.8+.29*v)*4.38,2.))+.05*(1.-smoothstep(.0,.24,v));
        light+=.115*exp(-v*14.)+.084*exp(-v*129.)+.028*sin(14.*x+7.*v);
        light+=.034*(fbm(p*vec2(12.,29.))-.5);
        float ripples=sin(y*745.-x*242.+23.*fbm(p*15.));
        light+=.013*ripples*(1.-smoothstep(.03,.25,x));
        c=vec3(1.,.875,.73)*light+vec3(.022,.018,.026);
    }
    frag=vec4(c+grit*(y>.4?.028:.011),1.);
}
