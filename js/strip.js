/* The strip: a path-traced phone, stored as one picture per light, put together here in WebGL2.
   The clips light the metal, the glass and the wall: each light picture is multiplied by the
   average colour of the clip that is passing that place. Lengths are centimetres. */
'use strict';
window.Strip = (() => {
  const CAM = 62, WALL = -6, WALLSIZE = 72, PH = 18.8, PW = 18.8 * .7;
  const W = 7.22, H = 15.46, T = .8, SW = W - .54, SH = H - .54, PITCH = SH + .3, RY = 9, RK = .02;
  const YAW = -27, PIT = 4, ROLL = 8;
  // The cut: one straight line through the whole picture, in cm on the plane of the phone: normal x, normal y, distance
  const LINE = (() => { const a = Math.atan(.46), n = [-Math.sin(a), Math.cos(a)]; return [n[0], n[1], n[0] * 0 + n[1] * 1.6]; })();
  const BEHIND = [6, 12, 10, 7, 8, 2];              // clips of the strip behind the phone
  const LANE = SW * 1.012 + .3;                     // from lane to lane: the clips lie as far apart sideways as one above the other
  const ZONES = [[-20, 8], [-12, 6.5], [0, 7.4], [12, 6.5], [20, 8]];

  const mul = (a, b) => { const r = []; for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) r.push(a[i*3]*b[j] + a[i*3+1]*b[3+j] + a[i*3+2]*b[6+j]); return r; };
  const rot = (ax, d) => { const c = Math.cos(d*Math.PI/180), s = Math.sin(d*Math.PI/180);
    return ax === 'x' ? [1,0,0, 0,c,-s, 0,s,c] : ax === 'y' ? [c,0,s, 0,1,0, -s,0,c] : [c,-s,0, s,c,0, 0,0,1]; };
  const RIG = mul(mul(rot('z', ROLL), rot('y', YAW)), rot('x', PIT));
  const RIGT = [RIG[0],RIG[3],RIG[6],RIG[1],RIG[4],RIG[7],RIG[2],RIG[5],RIG[8]];

  const HEAD = `#version 300 es
precision highp float; precision highp int;
uniform vec4 uView; // centre x, y; half width, half height, in cm at z = 0
vec4 project(vec3 p){ float w=(${CAM}.-p.z)/${CAM}.; vec2 n=(p.xy/w-uView.xy)/uView.zw; return vec4(n*w,0.,w); }
`;
  const LIGHT = `
uniform sampler2D uA,uB,uD; uniform vec3 uZ[5]; uniform float uKey,uDay,uS[7]; uniform float uSeed;
vec3 lin(vec3 c){ return pow(c,vec3(2.2)); }
vec3 tone(vec3 x){ x*=.9; return pow(clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.),vec3(1./2.2)); }
float dither(vec2 p){ return (fract(52.9829189*fract(dot(p+uSeed,vec2(.06711056,.00583715))))-.5)/255.; }
vec3 light(vec2 uv,vec3 tint){
  vec3 a=lin(texture(uA,uv).rgb), b=lin(texture(uB,uv).rgb), d=lin(texture(uD,uv).rgb)*uS[6];
  return tint*(uZ[1]*a.r*uS[1]+uZ[3]*a.g*uS[3]+uZ[2]*a.b*uS[2]+uZ[0]*b.r*uS[0]+uZ[4]*b.g*uS[4]+vec3(.93,.96,1.)*b.b*uS[5]*uKey)+d*uDay; }
`;
  const VQ = HEAD + `in vec2 a; out vec2 v; uniform vec4 uQuad; void main(){ v=a; if(uQuad.z>0.){ gl_Position=project(vec3((a-.5)*uQuad.zw,0.)); } else gl_Position=vec4(a*2.-1.,0.,1.); }`;
  const FWALL = HEAD + LIGHT + `in vec2 v; out vec4 o; uniform float uDim; uniform vec4 uGl[14]; uniform vec3 uGc[14];
void main(){ vec2 p=uView.xy+(v*2.-1.)*uView.zw; vec2 w=p*(${CAM}.+${-WALL}.)/${CAM}./${WALLSIZE}.+.5; vec3 c=light(clamp(w,.002,.998)*vec2(1,-1)+vec2(0,1),vec3(1.))*mix(uDim,1.,uDay);
  for(int i=0;i<14;i++){ if(uGl[i].w<=0.) continue; vec2 d=p-uGl[i].xy; float r=dot(d,d)/(uGl[i].z*uGl[i].z); c+=uGc[i]*uGl[i].w/((1.+r)*(1.+r)); }
  o=vec4(tone(c)+dither(gl_FragCoord.xy),1.); }`;
  const FPHONE = HEAD + LIGHT + `in vec2 v; out vec4 o; uniform sampler2D uM; uniform float uOpen;
void main(){ vec2 uv=vec2(v.x,1.-v.y); vec2 m=texture(uM,uv).rg; float a=smoothstep(.02,.98,m.r); if(a<.003) discard;
  vec3 c=tone(light(uv,vec3(1.03,1.,.96))/max(a,.05))*a; float s=min(m.g*uOpen,a);
  o=vec4(c+dither(gl_FragCoord.xy)*a,a-s); }`;
  // one clip of a lane. uP: place along the lane, sideways offset; uCurl: 1 = the ends curl towards the viewer, 0 = flat; uShift: the cut-off sheet slides away
  const VPOST = HEAD + `in vec2 a; out vec2 v; out float vz; out vec2 vq; uniform mat3 uRig; uniform vec4 uP; uniform vec2 uRange,uShift; uniform float uCurl;
void main(){ float y0=mix(uRange.x,uRange.y,a.y); float s=uP.x+y0; v=vec2(a.x,y0/${SH.toFixed(3)}+.5);
  float L=max(abs(s)-${RY}.,0.); float q=L/(1.+.12*pow(${RK}*L,1.4)*L*.2);
  vec3 p=uRig*vec3((a.x-.5)*${(SW*1.012).toFixed(3)}+uP.y,L>0.?sign(s)*(${RY}.+mix(L,q,uCurl)):s,${RK}*q*q*uCurl+${(T/2-.02).toFixed(3)});
  vz=p.z*uCurl; vq=p.xy*${CAM}./(${CAM}.-p.z); gl_Position=project(p); gl_Position.xy+=uShift/uView.zw*gl_Position.w; if(p.z>${CAM-6}.) gl_Position=vec4(9.,9.,9.,1.); }`;
  const FPOST = HEAD + `in vec2 v; in float vz; in vec2 vq; out vec4 o; uniform sampler2D uV,uO; uniform vec3 uClip,uCut; uniform vec2 uRes; uniform mat3 uRigF; uniform float uBlur,uSoft,uSide,uInside,uShade;
vec2 onScreen(vec2 p){ vec3 a=vec3(0.,0.,${CAM}.)*uRigF, d=vec3(p,-${CAM}.)*uRigF; return a.xy+d.xy*((${(T/2-.02).toFixed(3)}-a.z)/d.z); } // where the line of sight meets the plane of the screen
float box(vec2 p,vec2 h,float r){ vec2 k=abs(p)-h+r; return length(max(k,0.))+min(max(k.x,k.y),0.)-r; }
void main(){ float cd=(dot(vq,uCut.xy)-uCut.z)*uSide-.11, cw=fwidth(cd); if(uSide!=0.&&cd<-cw) discard;
  vec2 uv=vec2(v.x,1.-v.y); vec3 c=vec3(0.); vec4 ov=vec4(0.); float near=max(smoothstep(4.,30.,abs(vz))*.8,uSoft); const vec2 G=vec2(10.,4.);
  vec2 dx=dFdx(uv)*uClip.z/G, dy=dFdy(uv)*uClip.z/G, tv=vec2(textureSize(uV,0)), to=vec2(textureSize(uO,0)); float lv=log2(max(max(length(dx*tv),length(dy*tv)),.01)), lo=log2(max(max(length(dx*to),length(dy*to)),.01)); lv=max(lv-.35,0.)+near*2.5; lo=max(lo-.5,0.)+near*2.5;
  float span=max(uBlur,near*.035); int n=span>.004?9:1; float j=fract(52.98*fract(dot(gl_FragCoord.xy,vec2(.0671,.00584))))-.5;
  for(int i=0;i<n;i++){ float t=n>1?(float(i)+.5+j)/float(n)-.5:0.; vec2 q=uv+vec2(near*.05*sin(float(i)*2.4),t*span); q=clamp(q,vec2(.008,.004),vec2(.992,.996)); vec2 w=(uClip.xy+q*uClip.z)/G;
    c+=textureLod(uV,w,lv).rgb; ov+=textureLod(uO,w,lo); }
  c/=float(n); ov/=float(n); c*=1.-max(.2*(1.-uv.y/.14),.62*clamp((uv.y-.62)/.38,0.,1.)); c+=((fract(52.98*fract(dot(gl_FragCoord.xy,vec2(.0671,.00584))))-.5)/255.); c=c*(1.-ov.a)+ov.rgb;
  vec2 S=vec2(${SW.toFixed(2)},${SH.toFixed(2)}); float px=length(vec2(dFdx(v.x),dFdy(v.x)))*S.x+near*.14; float A=1.-smoothstep(-px,px*.2,box((v-.5)*S,S*.5,.62));
  if(uShade>0.||uInside>0.){ vec2 p=onScreen(uView.xy+(gl_FragCoord.xy/uRes*2.-1.)*uView.zw);
    if(uInside>0.) A*=1.-smoothstep(-px,0.,box(p,vec2(${(SW/2+.02).toFixed(3)},${(SH/2+.02).toFixed(3)}),.92));
    else c*=1.-uShade*.6*(1.-smoothstep(-.4,2.2,box(p-vec2(.35,-.4),vec2(${(W/2).toFixed(2)},${(H/2).toFixed(2)}),1.2))); }
  if(uSide!=0.) A*=smoothstep(-cw,cw*.4,cd);
  o=vec4(c*A,A); }`;
  // the near black card the lanes lie on. When it is cut it has a pale edge and throws a shadow on the daylight behind it
  const FSHEET = HEAD + `in vec2 v; out vec4 o; uniform vec3 uCut; uniform vec2 uShift; uniform float uSide,uAmt,uFar; void main(){ vec3 k=vec3(.030,.028,.028); if(uSide==0.){ o=vec4(k*uAmt,uAmt); return; }
  vec2 p=uView.xy+(v*2.-1.)*uView.zw-uShift; float d=(dot(p,uCut.xy)-uCut.z)*uSide, w=fwidth(d); float a=smoothstep(-w,w*.4,d); float e=1.-smoothstep(.10-w,.10+w,d); vec3 c=mix(k,vec3(.96,.92,.85),e);
  float sh=uFar*(.42*exp(min(d,0.)/.55)+.22*exp(min(d,0.)/2.2)); o=vec4(c*a,a+(1.-a)*sh); }`;
  // The strip behind the phone: position and width direction are read from a small table, one pair of rows per strip
  const VEXTRA = HEAD + `in vec2 a; out vec2 v; out float vz; out vec2 vq; uniform sampler2D uPath; uniform float uRow,uLen,uWide,uStart; uniform vec2 uSpan;
vec3 at(int r,float s){ float f=clamp(s/uLen,0.,1.)*127.; int i=int(min(floor(f),126.)); return mix(texelFetch(uPath,ivec2(i,r),0).xyz,texelFetch(uPath,ivec2(i+1,r),0).xyz,f-float(i)); }
void main(){ float s=mix(uSpan.x,uSpan.y,a.y); int r=int(uRow)*2; vec3 p=at(r,s)+normalize(at(r+1,s))*(a.x-.5)*uWide; v=vec2(a.x,(s-uStart)/(${SH.toFixed(3)}*uWide/${SW.toFixed(3)})); vq=p.xy; vz=p.z; gl_Position=project(p); }`;
  // the first daylight, through the slit
  const FSLIT = HEAD + `in vec2 v; out vec4 o; uniform vec3 uCut; uniform float uAmt; void main(){ vec2 p=uView.xy+(v*2.-1.)*uView.zw; float d=abs(dot(p,uCut.xy)-uCut.z); float l=exp(-d*d/.004)*.8+exp(-d/1.3)*.35; o=vec4(vec3(1.,.9,.72)*l*uAmt,0.); }`;
  const FSCREEN = HEAD + `in vec2 v; out vec4 o; uniform sampler2D uL; uniform vec3 uMix; void main(){ vec2 q=vec2(v.x*.5,1.-v.y); vec3 a=texture(uL,q).rgb; float n=uMix.y; vec2 r=vec2(v.x,1.-v.y);
  // the notice drops in: sampled with a small offset and scale about its own centre
  vec2 c=vec2(.5,.363); float s=mix(.86,1.,n); vec2 w=(r-c-vec2(0.,-.05*(1.-n)))/s+c; vec3 b=texture(uL,vec2(w.x*.5+.5,w.y)).rgb; vec2 h=abs(w-c)-vec2(.458,.0488); vec2 px=h*vec2(1.,2.238); float rd=.07; vec2 k=max(px+rd,0.); float d=length(k)-rd; float m=smoothstep(.004,-.004,d)*clamp(n*1.6,0.,1.);
  vec2 e=(abs(v-.5)-.5)*vec2(${SW.toFixed(2)},${SH.toFixed(2)})+1.; float cr=length(max(e,0.))-1.; float al=smoothstep(.09,.05,cr); o=vec4(mix(a,b,m)*uMix.x,1.)*al; }`;

  /* The strip behind the phone on the first screen: x, y, depth and angle, in cm as seen on the plane of the phone.
     It runs off as soon as the lanes come in. */
  const WIDE = [{ wide: 1, soft: .22, pts: [[12, -21, -4.6, 6], [9, -8, -5, 10], [4.5, 3, -5, 16], [.5, 11, -4.6, 18], [-3, 20, -4, 16]] }];
  const TALL = [{ wide: 1, soft: .22, pts: [[7, -30, -4.6, 6], [6.5, -14, -5, 8], [5, 0, -5, 12], [2.5, 14, -4.6, 14]] }];
  let paths = [], pathKey = '';
  function buildPaths(tall) {
    const key = tall ? 'tall' : 'wide'; if (key === pathKey) return; pathKey = key; const defs = tall ? TALL : WIDE, M = 128, data = new Float32Array(M * 4 * 2 * defs.length);
    paths = defs.map((d, row) => {
      const P = d.pts.map(([x, y, z, a]) => { const f = (CAM - z) / CAM; return [x * f, y * f, z, a * Math.PI / 180]; }), dense = [], n = P.length;
      for (let i = 0; i < n - 1; i++) for (let j = 0; j < 60; j++) { const t = j / 60, a = P[Math.max(0, i - 1)], b = P[i], c = P[i + 1], e = P[Math.min(n - 1, i + 2)]; dense.push([0, 1, 2, 3].map(m => .5 * (2 * b[m] + (c[m] - a[m]) * t + (2 * a[m] - 5 * b[m] + 4 * c[m] - e[m]) * t * t + (3 * b[m] - a[m] - 3 * c[m] + e[m]) * t * t * t))); }
      dense.push(P[n - 1]); const L = [0]; for (let i = 1; i < dense.length; i++) L.push(L[i - 1] + Math.hypot(...[0, 1, 2].map(m => dense[i][m] - dense[i - 1][m]))); const len = L[L.length - 1], pos = []; let i = 0;
      for (let m = 0; m < M; m++) { const s = len * m / (M - 1); while (i < L.length - 2 && L[i + 1] < s) i++; const t = Math.min(1, (s - L[i]) / (L[i + 1] - L[i] || 1)); pos.push(dense[i].map((x, q) => x + (dense[i + 1][q] - x) * t)); }
      pos.forEach((p, m) => { const a = pos[Math.max(0, m - 1)], b = pos[Math.min(M - 1, m + 1)]; let t = [b[0] - a[0], b[1] - a[1], b[2] - a[2]]; const tl = Math.hypot(...t); t = t.map(x => x / tl); let w = [Math.cos(p[3]), Math.sin(p[3]), 0]; const dt = w[0] * t[0] + w[1] * t[1]; w = w.map((x, q) => x - t[q] * dt); const wl = Math.hypot(...w);
        data.set([p[0], p[1], p[2], 0], (row * 2 * M + m) * 4); data.set([w[0] / wl, w[1] / wl, w[2] / wl, 0], ((row * 2 + 1) * M + m) * 4); });
      return { ...d, row, len, pos };
    });
    tex.path = tex.path || gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, tex.path); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA32F, M, 2 * defs.length, 0, gl.RGBA, gl.FLOAT, data); for (const q of [gl.TEXTURE_MIN_FILTER, gl.TEXTURE_MAG_FILTER]) gl.texParameteri(gl.TEXTURE_2D, q, gl.NEAREST);
  }
  let gl, canvas, P = {}, tex = {}, buf, strip, quad, ready = false, lost = false, opts, video, videoOn = false, S7, AVG, RECT, ORDER;
  // Loading is cut into short steps, so that a slow phone can answer a touch in between
  const rest = () => new Promise(r => setTimeout(r, 0));
  function compile(vs, fs) {
    const p = gl.createProgram(), sh = [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]].map(([t, s]) => { const h = gl.createShader(t); gl.shaderSource(h, s); gl.compileShader(h); gl.attachShader(p, h); return h; });
    gl.bindAttribLocation(p, 0, 'a'); gl.linkProgram(p); return { p, sh };
  }
  function finish({ p, sh }) {
    if (!gl.getProgramParameter(p, gl.LINK_STATUS) && !gl.isContextLost()) throw Error(sh.map(h => gl.getShaderInfoLog(h)).join(' ') + gl.getProgramInfoLog(p));
    const u = {}, n = gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS) || 0;
    for (let i = 0; i < n; i++) { const k = gl.getActiveUniform(p, i).name.replace('[0]', ''); u[k] = gl.getUniformLocation(p, k); }
    return { p, u };
  }
  function texture(src, mip, pre) {
    const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, !!pre); gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, src); gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    for (const a of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T]) gl.texParameteri(gl.TEXTURE_2D, a, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, mip ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR); if (mip) gl.generateMipmap(gl.TEXTURE_2D); return t;
  }
  // decoded away from the main thread where the browser can do that
  const image = async (u, pre) => {
    try { return await createImageBitmap(await (await fetch(u, { priority: 'low' })).blob(), { premultiplyAlpha: pre ? 'premultiply' : 'none', colorSpaceConversion: 'none' }); }
    catch { const i = new Image(); i.src = u; await i.decode(); return i; }
  };
  const MIPS = new Set(['pA', 'pB', 'pD', 'pM', 'feed', 'posts', 'lock']);
  const FILES = { pA: 'scene/p-A.avif', pB: 'scene/p-B.avif', pD: 'scene/p-D.avif', pM: 'scene/p-M.avif', wA: 'scene/w-A.avif', wB: 'scene/w-B.avif', wD: 'scene/w-D.avif', feed: 'media/feed.avif', posts: 'media/posts.webp', lock: 'media/lock.avif' };
  async function setup() {
    tex = {}; P = {}; pathKey = ''; lastV = -1;   // after a lost context nothing old may be used
    const ext = gl.getExtension('KHR_parallel_shader_compile'), src = { wall: [VQ, FWALL], phone: [VQ, FPHONE], post: [VPOST, FPOST], screen: [VPOST, FSCREEN], extra: [VEXTRA, FPOST], slit: [VQ, FSLIT], sheet: [VQ, FSHEET] }, wait = {};
    const pics = Object.entries(FILES).map(([k, u]) => [k, image(u, k === 'posts')]); pics.forEach(([, p]) => p.catch(() => {}));
    for (const k in src) { wait[k] = compile(...src[k]); await rest(); }
    buf = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, buf); const N = 28, d = [0,0, 1,0, 0,1, 1,1];
    for (let i = 0; i <= N; i++) d.push(0, i / N, 1, i / N);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(d), gl.STATIC_DRAW); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0); strip = [4, 2 * N + 2];
    for (const [k, p] of pics) { const i = await p; tex[k] = texture(i, MIPS.has(k), k === 'posts'); if (i.close) i.close(); await rest(); }
    for (const k in wait) { while (ext && !gl.isContextLost() && !gl.getProgramParameter(wait[k].p, ext.COMPLETION_STATUS_KHR)) await new Promise(r => setTimeout(r, 12)); P[k] = finish(wait[k]); await rest(); }
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.disable(gl.DEPTH_TEST);
  }
  async function start(c, o) {
    canvas = c; opts = o; S7 = o.scales; AVG = o.avg; RECT = o.rect; ORDER = o.lanes;
    gl = c.getContext('webgl2', { alpha: false, antialias: true, powerPreference: 'high-performance', failIfMajorPerformanceCaveat: true }); if (!gl) throw Error('no webgl2');
    c.addEventListener('webglcontextlost', e => { e.preventDefault(); lost = true; });
    c.addEventListener('webglcontextrestored', () => setup().then(() => { if (gl.isContextLost()) return; lost = false; c.dispatchEvent(new Event('stripback')); }, () => {}));
    await rest(); await setup(); ready = true;
  }
  function useVideo(v) { video = v; }
  let lastV = -1;
  function feedVideo() {
    if (!video || video.readyState < 2 || video.currentTime === lastV) return; lastV = video.currentTime;
    gl.bindTexture(gl.TEXTURE_2D, tex.feed); gl.pixelStorei(gl.UNPACK_COLORSPACE_CONVERSION_WEBGL, gl.NONE);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, video); gl.generateMipmap(gl.TEXTURE_2D);
  }
  const bind = (u, unit, t) => { gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, t); gl.uniform1i(u, unit); };
  const mod = (a, n) => ((a % n) + n) % n, clamp = (x, a = 0, b = 1) => Math.min(b, Math.max(a, x)), smooth = (a, b, x) => { x = clamp((x - a) / (b - a)); return x * x * (3 - 2 * x); };
  function clipColour(n, time) { const a = AVG[n], f = mod(time * 2, a.length), i = Math.floor(f), t = f - i, p = a[i], q = a[(i + 1) % a.length]; return p.map((x, k) => x + (q[k] - x) * t); }

  // lane 0 is the phone's own; the order of clips repeats every five lanes, so the same clip is never near itself
  const clipAt = (lane, n) => { const o = ORDER[mod(lane, 5)]; return o[mod(n, o.length)]; };

  /* s: {pos: place of the phone's lane in clips, speed: clips per frame, run: 0..1 scroll, lanes: [{l, x, pos, speed}], wall: 0..1 the lanes cover the studio,
         cut: 0..1, note: 0..1, view: [cx, cy, height in cm], tall, dim, key, sun, glow} */
  function draw(s) {
    const cutLine = s.line || LINE;
    if (!ready || lost) return;
    const w = canvas.width, h = canvas.height, hy = s.view[2] / 2, view = [s.view[0], s.view[1], hy * w / h, hy], c = s.cut, cutting = c > 0;
    gl.viewport(0, 0, w, h); feedVideo();
    const time = video ? video.currentTime : 0, z = [], lit = smooth(.04, .5, c), curl = 1 - smooth(0, .8, s.wall), near = s.lanes.filter(e => Math.abs(e.l) === 1);
    const away = c <= 0 ? 0 : .11 * smooth(0, .1, c) + 17 * clamp((c - .1) / .9) + 13 * Math.pow(clamp((c - .1) / .9), 6);   // how far each half has gone, in cm
    ZONES.forEach(([y0, hw]) => { // which clips pass this place, weighted by nearness
      const acc = [0, 0, 0]; let sum = 0;
      for (let k = -3; k <= 3; k++) { const y = y0 + hw * k / 4, wt = 1 - Math.abs(k) / 4, add = (l, pos, m) => { const q = clipColour(clipAt(l, Math.round(pos - y / PITCH)), time); sum += m; for (let j = 0; j < 3; j++) acc[j] += q[j] * m; }; add(0, s.pos, wt); for (const e of near) add(e.l, e.pos, wt * .5 * s.wall); }
      const l = Math.max(.02, (acc[0] + acc[1] + acc[2]) / 3 / sum); // even the dark clips give some light
      z.push(...acc.map(x => { x /= sum; return Math.max(0, l + (x - l) * 1.35) * (1 / (l + .16)) * .30 * s.glow; }));
    });
    const lights = (p, a, b, d, pre, key, day) => { gl.uniform4fv(p.u.uView, view); bind(p.u.uA, 0, a); bind(p.u.uB, 1, b); bind(p.u.uD, 2, d); gl.uniform3fv(p.u.uZ, z.map(x => x * (1 - day))); gl.uniform1f(p.u.uKey, key * (1 - day)); gl.uniform1f(p.u.uDay, day * s.sun); gl.uniform1f(p.u.uSeed, 0);
      gl.uniform1fv(p.u.uS, ['z0', 'z1', 'z2', 'z3', 'z4', 'key', 'day'].map(n => S7[pre + n])); };

    // the strip behind the phone, only on the first screen
    const list = [], glow = new Float32Array(56), gcol = new Float32Array(42); let ng = 0;
    if (s.wall < 1 && !cutting) { buildPaths(s.tall); const e = paths[0], out = 5200 * s.run * s.run, travel = e.len + 20 + s.pos0 * PITCH * .5 + out, post = SH, step = PITCH, n1 = Math.floor((travel - out) / step);
      for (let n = Math.max(0, Math.floor((travel - e.len) / step)); n <= n1; n++) { const s1 = Math.min(e.len, travel - n * step), start = travel - n * step - post, s0 = Math.max(0, start); if (s1 - s0 < .02) continue; const mid = e.pos[Math.round((s0 + s1) / 2 / e.len * 127)], id = BEHIND[mod(n, 6)];
        list.push({ e, id, s0, s1, start });
        if (ng < 14) { const q = clipColour(id, time), f = CAM / (CAM - mid[2]), m = (q[0] + q[1] + q[2]) / 3; glow.set([mid[0] * f, mid[1] * f, 6 + mid[2] * .3, .42 * smooth(0, 12, s1 - s0)], ng * 4); gcol.set(q.map(x => Math.max(0, m + (x - m) * 1.4) / (m + .16)), ng * 3); ng++; } } }

    // studio or daylight. Behind the closed wall it is not drawn at all
    if (s.wall < 1 || cutting) { gl.disable(gl.BLEND); gl.useProgram(P.wall.p); gl.uniform4fv(P.wall.u.uGl, glow); gl.uniform3fv(P.wall.u.uGc, gcol); lights(P.wall, tex.wA, tex.wB, tex.wD, 'w-', s.key * .12, cutting ? 1 : 0); gl.uniform4f(P.wall.u.uQuad, 0, 0, 0, 0); gl.uniform1f(P.wall.u.uDim, s.dim); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); gl.enable(gl.BLEND); }
    const clip = (u, id) => gl.uniform3fv(u, RECT[id]), pic = p => { gl.useProgram(p.p); gl.uniform4fv(p.u.uView, view); bind(p.u.uV, 0, tex.feed); bind(p.u.uO, 1, tex.posts); gl.uniform3fv(p.u.uCut, cutLine); gl.uniform2f(p.u.uRes, w, h); gl.uniformMatrix3fv(p.u.uRigF, false, RIGT); gl.uniform1f(p.u.uInside, 0); gl.uniform1f(p.u.uShade, 0); gl.uniform1f(p.u.uSide, 0); };
    if (list.length) { const p = P.extra; pic(p); bind(p.u.uPath, 2, tex.path); gl.uniform1f(p.u.uSoft, .22); gl.uniform1f(p.u.uBlur, 0); gl.uniform1f(p.u.uRow, 0); gl.uniform1f(p.u.uWide, SW);
      for (const q of list) { gl.uniform1f(p.u.uLen, q.e.len); gl.uniform2f(p.u.uSpan, q.s0, q.s1); gl.uniform1f(p.u.uStart, q.start); clip(p.u.uClip, q.id); gl.drawArrays(gl.TRIANGLE_STRIP, strip[0], strip[1]); } }

    // the wall of lanes: whole, or cut into two stiff sheets
    const seen = s.probe ? [] : null, lane = (e, side, shift, inside) => { const p = P.post, cy = view[1], reach = view[3] * 1.5 + 6; gl.uniform1f(p.u.uBlur, Math.min(.07, Math.abs(e.speed) * .5)); gl.uniform1f(p.u.uShade, e.l && !inside ? s.wall * (1 - lit) : 0); gl.uniform1f(p.u.uInside, inside ? 1 : 0);
      for (let n = Math.floor(e.pos - (cy + reach) / PITCH - .5); n <= Math.ceil(e.pos - (cy - reach) / PITCH + .5); n++) { const y = (e.pos - n) * PITCH;
        // skip what is off the picture
        const q = [[-1, -1], [1, -1], [-1, 1], [1, 1], [0, 0]].map(([i, j]) => { const v = [e.x + i * SW / 2, y + j * SH / 2, T / 2], r = [0, 3, 6].map(k => RIG[k] * v[0] + RIG[k + 1] * v[1] + RIG[k + 2] * v[2]), f = CAM / (CAM - Math.min(r[2], CAM - 8)); return [(r[0] * f + shift[0] - view[0]) / view[2], (r[1] * f + shift[1] - view[1]) / view[3]]; });
        if (e.l && (q.every(v => v[0] < -1) || q.every(v => v[0] > 1) || q.every(v => v[1] < -1) || q.every(v => v[1] > 1))) continue;
        const id = clipAt(e.l, n); if (seen && !inside && !(q.every(v => v[0] < -1) || q.every(v => v[0] > 1) || q.every(v => v[1] < -1) || q.every(v => v[1] > 1))) seen.push([id, e.l, q[4][0] * view[2] / view[3], q[4][1], Math.abs(q[4][0]) < 1 ? 1 : 0]);
        clip(p.u.uClip, id); gl.uniform4f(p.u.uP, y, e.x, 0, 0); gl.uniform2f(p.u.uRange, -SH / 2, SH / 2); gl.drawArrays(gl.TRIANGLE_STRIP, strip[0], strip[1]); } };
    const wall = (side, inside) => { const g = away * side, shift = s.apart ? s.apart[side < 0 ? 0 : 1] : [cutLine[0] * g + cutLine[1] * g * .35, cutLine[1] * g - cutLine[0] * g * .35];
      if (!inside && s.wall > 0) { const p = P.sheet; gl.useProgram(p.p); gl.uniform4fv(p.u.uView, view); gl.uniform4f(p.u.uQuad, 0, 0, 0, 0); gl.uniform3fv(p.u.uCut, cutLine); gl.uniform2fv(p.u.uShift, shift); gl.uniform1f(p.u.uSide, side); gl.uniform1f(p.u.uAmt, smooth(0, .8, s.wall)); gl.uniform1f(p.u.uFar, smooth(.4, 2.5, away)); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); }
      const p = P.post; pic(p); gl.uniformMatrix3fv(p.u.uRig, false, RIGT); gl.uniform1f(p.u.uSoft, 0); gl.uniform1f(p.u.uCurl, curl); gl.uniform2fv(p.u.uShift, shift); gl.uniform1f(p.u.uSide, side);
      if (!inside) for (const e of s.lanes) lane(e, side, shift, false); lane({ l: 0, x: 0, pos: s.pos, speed: s.speed }, side, shift, inside); };
    if (!cutting) wall(0, false); else if (c < 1) { wall(-1, false); wall(1, false); }
    // the glass: dark and empty behind the parting halves, then the evening picture and one message
    if (cutting) { const p = P.screen; gl.useProgram(p.p); gl.uniform4fv(p.u.uView, view); gl.uniformMatrix3fv(p.u.uRig, false, RIGT); bind(p.u.uL, 0, tex.lock); gl.uniform4f(p.u.uP, 0, 0, 0, 0); gl.uniform1f(p.u.uCurl, 0); gl.uniform2f(p.u.uShift, 0, 0); gl.uniform2f(p.u.uRange, -SH / 2 - .05, SH / 2 + .05); gl.uniform3f(p.u.uMix, smooth(.5, .78, c), s.note, 0); gl.drawArrays(gl.TRIANGLE_STRIP, strip[0], strip[1]); if (c < 1) { wall(-1, true); wall(1, true); } }
    gl.useProgram(P.phone.p); lights(P.phone, tex.pA, tex.pB, tex.pD, 'p-', s.key, lit); bind(P.phone.u.uM, 3, tex.pM); gl.uniform4f(P.phone.u.uQuad, 0, 0, PW, PH); gl.uniform1f(P.phone.u.uOpen, 1); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    const slit = smooth(0, .03, c) * (1 - smooth(.1, .26, c)); if (slit > 0) { gl.useProgram(P.slit.p); gl.uniform4fv(P.slit.u.uView, view); gl.uniform4f(P.slit.u.uQuad, 0, 0, 0, 0); gl.uniform3fv(P.slit.u.uCut, cutLine); gl.uniform1f(P.slit.u.uAmt, slit); gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); }
    return seen;
  }
  return { start, draw, useVideo, smooth, clamp, LANE };
})();
