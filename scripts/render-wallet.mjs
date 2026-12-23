// Render the original web illustration for Android. No downloaded artwork or account data.
import { chromium } from '@playwright/test'
import { readFile, mkdir } from 'node:fs/promises'
const asset = async name => 'data:image/svg+xml;base64,'+(await readFile('website/public/'+name+'.svg')).toString('base64')
const browser = await chromium.launch({ channel:'chrome' })
try {
  const page = await browser.newPage({ viewport:{ width:1000, height:560 } })
  await page.setContent(`<style>
    body{margin:0}
    img,div{position:absolute}
    img{width:100%}
    #car{left:72.8%;top:12.3%;width:18%}
    div{inset:0;background:linear-gradient(95deg,#081c3510,#0a244374 47%,transparent 65%)}
    </style><img src="${await asset('pass')}"><img id="car" src="${await asset('car')}"><div></div>`)
  const dir='android/app/src/main/res/drawable-nodpi'
  await mkdir(dir,{recursive:true})
  await page.screenshot({path:dir+'/mountain_pass.png'})
} finally {
  await browser.close()
}
