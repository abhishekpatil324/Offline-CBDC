import {
  CanvasTexture, ExtrudeGeometry, Mesh, PerspectiveCamera, Scene, ShaderMaterial,
  Shape, Vector3, WebGLRenderer
} from 'three'

// Red, green and blue store separate masks for ink, chrome inlay and the chip.
function engrave(reverse: boolean, digits: string) {
  const canvas = document.createElement('canvas')
  canvas.width = 2000
  canvas.height = 1260
  const c = canvas.getContext('2d')!
  c.scale(2, 2)
  c.fillStyle = '#000'
  c.fillRect(0, 0, 1000, 630)
  const ink = '#f00', foil = '#0f0'
  c.fillStyle = ink
  c.lineJoin = 'round'
  c.lineCap = 'round'
  const type = (s: string, x: number, y: number, size: number, spacing = 0, weight = 600) => {
    c.font = weight + ' ' + size + 'px Arial,sans-serif'
    c.letterSpacing = spacing + 'px'
    c.fillText(s,x,y)
  }
  if (reverse) {
    c.fillStyle = '#060000'
    c.fillRect(0,67,1000,122)
    c.fillStyle = ink
    type('OFFLINE LIMIT',63,320,23,3)
    type('₹500',56,452,118,-5)
    type('PER DEMO WALLET',63,530,21,3)
    c.strokeStyle=foil
    c.lineWidth=8
    for(let i=0;i<7;i++){
      c.beginPath()
      c.arc(778,394,28+22*i,-.92,.92)
      c.stroke()
    }
  } else {
    type('RELAY',62,115,70,-4,900)
    c.fillStyle=foil
    c.save()
    c.translate(652,196)
    c.scale(5.2,5.2)
    c.fill(new Path2D('M9 2H47L40 13H2Z M8 17H37L30 28H1Z M21 32H29L38 46H22L14 34H3L5 32Z'))
    c.restore()
    c.strokeStyle=ink
    c.lineWidth=5.4
    for(let i=0;i<4;i++){
      c.beginPath()
      c.arc(864,91,18+i*13,-.63,.63)
      c.stroke()
    }
    c.fillStyle=ink
    for(let block=0;block<3;block++)for(let dot=0;dot<4;dot++){
      c.beginPath()
      c.arc(74+block*112+dot*20,543,5.4,0,Math.PI*2)
      c.fill()
    }
    type(digits,394,557,40,3,500)
    type('₹',879,564,56,0,600)
    c.save()
    c.translate(73,258)
    c.beginPath()
    c.roundRect(0,0,148,116,18)
    c.clip()
    c.fillStyle='#00f'
    c.fillRect(0,0,148,116)
    c.strokeStyle='#000'
    c.lineWidth=2.8
    c.stroke(new Path2D('M53 0V24L40 35V80L53 92V116M95 0V24L108 35V80L95 92V116M0 33H41M107 33H148M0 81H41M107 81H148M0 57H40M108 57H148M53 24H95M53 92H95'))
    c.beginPath()
    c.roundRect(2,2,144,112,16)
    c.stroke()
    c.restore()
  }
  const map = new CanvasTexture(canvas)
  map.anisotropy=4
  return map
}

const vertexShader = `
varying vec3 vLocal;
varying vec3 vNormal;
varying vec3 vEye;
void main(){
  vLocal=position;
  vNormal=normalMatrix*normal;
  vec4 p=modelViewMatrix*vec4(position,1.);
  vEye=-p.xyz;
  gl_Position=projectionMatrix*p;
}`

const fragmentShader = `
uniform sampler2D frontMap;
uniform sampler2D backMap;
uniform vec3 metal;
uniform float lightAngle;
varying vec3 vLocal;
varying vec3 vNormal;
varying vec3 vEye;
float stripe(float p, float w) {return exp(-p*p/(w*w));}
float grain(vec2 st) {
  vec3 p=fract(vec3(st.xyx)*vec3(.1031,.103,.0973));
  p+=dot(p,p.yzx+33.33);
  return fract((p.x+p.y)*p.z)-.5;
}
vec3 coating(vec2 uv){
  return mix(texture2D(backMap,uv).rgb,texture2D(frontMap,uv).rgb,step(0.,vLocal.z));
}
void main(){
  bool flip=vLocal.z<0.;
  vec2 uv=vec2(vLocal.x*(flip?-1.:1.)+.5,vLocal.y/.63+.5);
  vec3 eye=normalize(vEye);
  vec3 n=normalize(vNormal);
  vec3 r=reflect(-eye,n);
  vec2 p=uv-.5;
  float a=p.x*.77+p.y*.53+r.x*.36+r.y*.23+lightAngle;
  float b=p.x*.21-p.y*.73+r.y*.29+r.x*.15;
  float noise=grain(floor(uv*vec2(1400.,870.)));
  float brushed=grain(floor(uv*vec2(42.,1250.)));
  vec3 white=vec3(.92,.966,1.);
  vec3 tint=metal;
  float broad=.72*stripe(a+.35,.24)+.68*stripe(a-.51,.22)+.43*stripe(b-.50,.37);
  vec3 base=tint*(.16+.61*broad)+white*(.042+pow(broad,2.)*.19);
  base+=white*(.042*noise+.034*brushed);
  // Anti-aliased relief follows a series of engraved curves.
  float sweep=uv.x+.095*sin(uv.y*4.5+uv.x*2.4)+.095*(1.-uv.y);
  float ridge=53.*sweep+7.*uv.y;
  float ridgeAmp=smoothstep(.24,.82,sweep)*(1.-smoothstep(.88,1.2,uv.y));
  float pattern=sin(ridge*6.283);
  float detail=1.-smoothstep(.26,.72,fwidth(ridge));
  base+=detail*ridgeAmp*(tint*.12+white*.045)*
    (pattern*.75+.95*pow(max(0.,pattern),5.)-.19);
  base+=tint*stripe(sweep-.71,.012)*.24;
  vec3 mask=coating(uv);
  vec3 bevel=coating(uv+vec2(.002,.003))-coating(uv-vec2(.002,.003));
  float shine=.52+.32*sin(14.*a+2.*r.y)+.16*cos(22.*b);
  vec3 chrome=mix(tint*.33,white,clamp(shine+.15,0.,1.));
  vec3 chip=mix(vec3(.55,.45,.27),vec3(1.,.955,.78),.5+.46*sin(a*38.+b*5.));
  vec3 letters=mix(white,vec3(.1,.12,.17),smoothstep(.77,1.05,broad));
  if(flip) {
    base*=1.-.55*(1.-smoothstep(.3,.64,uv.x));
    base*=mix(1.,.1,step(.697,uv.y)*step(uv.y,.895));
    letters=white;
  }
  base=mix(base,letters,mask.r);
  base=mix(base,chrome,mask.g);
  base=mix(base,chip,mask.b);
  base+=white*dot(bevel,vec3(-.16,-.53,.22));
  float rim=1.-smoothstep(.0005,.0037,.008-abs(vLocal.z));
  float band=.45+.47*cos(r.y*7.+r.x*6.);
  vec3 side=mix(tint*.18,white,band);
  if(abs(vLocal.z)<.0047)side*=.37;
  base=mix(side,base,rim);
  vec2 d=abs(vLocal.xy)-vec2(.451,.266);
  float edge=length(max(d,0.))+min(max(d.x,d.y),0.)-.049;
  base+=white*(.4+.42*band)*smoothstep(-.0038,.0005,edge)*rim;
  gl_FragColor=vec4(base,1.);
}`

function body() {
  const outline=new Shape()
  const r=.045, w=.497, h=.312
  outline.moveTo(-w+r,-h)
  outline.lineTo(w-r,-h)
  outline.absarc(w-r,-h+r,r,-Math.PI/2,0,false)
  outline.lineTo(w,h-r)
  outline.absarc(w-r,h-r,r,0,Math.PI/2,false)
  outline.lineTo(-w+r,h)
  outline.absarc(-w+r,h-r,r,Math.PI/2,Math.PI,false)
  outline.lineTo(-w,-h+r)
  outline.absarc(-w+r,-h+r,r,Math.PI,Math.PI*1.5,false)
  return new ExtrudeGeometry(outline,{
    depth:.010,bevelThickness:.003,bevelSize:.003,bevelSegments:5,curveSegments:18
  }).center()
}

export const surfaces = [
  [.46,.66,.92], [1.,.48,.265], [.32,.84,.69], [.7,.71,.75]
]

export function createCard(canvas:HTMLCanvasElement,digits:string) {
  const renderer=new WebGLRenderer({canvas,alpha:true,antialias:true,powerPreference:'low-power'})
  const scene=new Scene()
  const camera=new PerspectiveCamera(30,1,.1,12)
  camera.position.z=2.7
  const front=engrave(false,digits),back=engrave(true,digits)
  const uniforms={
    frontMap:{value:front},backMap:{value:back},lightAngle:{value:0},
    metal:{value:new Vector3(...surfaces[0])}
  }
  const material=new ShaderMaterial({uniforms,vertexShader,fragmentShader})
  const geometry=body()
  const card=new Mesh(geometry,material)
  scene.add(card)
  return {
    resize(size:number){
      renderer.setPixelRatio(Math.min(2,window.devicePixelRatio,1350/size))
      renderer.setSize(size,size,false)
    },
    render(x:number,y:number,z:number,finish:number,light:number){
      card.rotation.set(x,y,z,'ZXY')
      uniforms.lightAngle.value=light
      uniforms.metal.value.fromArray(surfaces[finish])
      renderer.render(scene,camera)
    },
    dispose(){
      front.dispose();back.dispose();material.dispose();geometry.dispose();renderer.dispose()
    }
  }
}
