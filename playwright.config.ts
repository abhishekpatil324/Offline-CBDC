import {defineConfig} from '@playwright/test'
export default defineConfig({
  testDir:'e2e', timeout:60000, workers:1,
  use:{channel:'chrome',launchOptions:{args:['--enable-unsafe-swiftshader']}},
  webServer:['website','dashboard'].map((name,i)=>({
    command:'npm run '+name, url:'http://127.0.0.1:'+(5173+i),reuseExistingServer:true
  }))
})
