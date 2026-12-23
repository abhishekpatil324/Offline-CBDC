import { Canvas, useFrame } from '@react-three/fiber'
import { useRef } from 'react'
import { Mesh, MathUtils } from 'three'

// Broad luminous panels and dark studio flags reflected by a single continuous tube.
const vertex = `
varying vec3 n;
varying vec3 eye;
uniform float time;
void main(){
  float twist=sin(6.2831853*uv.x*6. + time);
  vec3 pos=position + normal*(.065*twist);
  n=normalMatrix*normal;
  vec4 p=modelViewMatrix*vec4(pos,1.);
  eye=-p.xyz;
  gl_Position=projectionMatrix*p;
}`
const fragment = `
varying vec3 n;
varying vec3 eye;
float panel(float x,float width,float blur){
  return 1.-smoothstep(width,width+blur,abs(x));
}
void main(){
  vec3 N=normalize(n), V=normalize(eye), r=reflect(-V,N);
  float h=r.y+.22*sin(4.*r.x+1.2*r.z)+.09*r.z;
  float fresnel=pow(1.-abs(dot(N,V)),3.);
  vec3 c=vec3(.028,.035,.05);
  c+=vec3(.74,.79,.86)*smoothstep(-.25,1.,h);
  c+=vec3(.93,.96,1.)*panel(h-.49,.045,.22);
  c+=vec3(.62,.67,.76)*panel(h+.57,.025,.27);
  c+=vec3(.85,.94,1.)*panel(h+.41,.009,.018);
  c+=vec3(.95,1.,1.)*panel(h-.12,.006,.014);
  c+=vec3(.7,.93,.88)*panel(r.x+.76,.035,.08)*smoothstep(-.4,1.,r.z);
  c*=1.-.9*panel(r.x-.51+.18*r.y,.075,.11);
  c+=vec3(.47,.6,.65)*fresnel;
  gl_FragColor=vec4(c,1.);
}`

function Ribbon({still}:{still:boolean}){
  const ref=useRef<Mesh>(null!)
  useFrame(({pointer,clock},dt)=>{
    const m=ref.current
    const t=still?0:clock.elapsedTime
    const scroll=still?0:Math.min(window.scrollY/innerHeight,1)
    m.rotation.x=MathUtils.damp(m.rotation.x,.26+pointer.y*.4+scroll*1.5,4,dt)
    m.rotation.y=MathUtils.damp(m.rotation.y,-.3+pointer.x*.5+Math.sin(t*.4)*.16,4,dt)
    m.rotation.z=.32+.09*Math.cos(t*.32)+scroll
    if ('uniforms' in m.material) (m.material.uniforms as {time:{value:number}}).time.value=t*.65
  })
  return <mesh ref={ref}>
    <torusKnotGeometry args={[1.38,.48,384,72,2,3]}/>
    <shaderMaterial vertexShader={vertex} fragmentShader={fragment} uniforms={{time:{value:0}}}/>
  </mesh>
}
export default function Chrome(){
  const still=matchMedia('(prefers-reduced-motion: reduce)').matches
  return <Canvas camera={{position:[0,0,8.45],fov:39}} dpr={[1,1.6]} frameloop={still?'demand':'always'}>
    <Ribbon still={still}/>
  </Canvas>
}
