// Run only on GitHub Actions using a local fixture server. No production secrets or traffic.
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {readFile} from 'node:fs/promises';
import {chromium} from 'playwright';
const files={
 '/dashboard.mjs':new URL('./dashboard.mjs',import.meta.url),
 '/view-model.mjs':new URL('./view-model.mjs',import.meta.url),
 '/dashboard.css':new URL('./dashboard.css',import.meta.url)
};
const html='<!doctype html><html lang="es"><meta name="viewport" content="width=device-width, initial-scale=1"><link rel="stylesheet" href="/dashboard.css"><body style="margin:0"><div id="root"></div><script type="module">import {mountOperationsDashboard} from "/dashboard.mjs";mountOperationsDashboard(document.querySelector("#root"),{readReport:async()=>({schemaVersion:1,observedAt:new Date().toISOString(),summary:"Fixture",intelligence:{mode:"statistical",validated:false,reason:"model_disabled",runtime:{state:"passed",checkedAt:new Date().toISOString(),durationMs:1.25}}})});</script></body></html>';
const server=createServer(async(req,res)=>{
 if(req.url==='/'){res.setHeader('Content-Type','text/html');res.end(html);return;}
 if(!files[req.url]){res.statusCode=404;res.end();return;}
 res.setHeader('Content-Type',req.url.endsWith('.css')?'text/css':'text/javascript');res.end(await readFile(files[req.url]));
});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
let browser;
try{
 browser=await chromium.launch({headless:true});
 for(const viewport of [{width:375,height:667},{width:1280,height:720}]){
  const page=await browser.newPage({viewport,deviceScaleFactor:1});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.goto('http://127.0.0.1:'+server.address().port);
  await page.getByText('Modo estadístico',{exact:true}).first().waitFor();
  const nav=page.getByRole('navigation',{name:'Aurelis Operations Intelligence'});
  const bounds=await nav.boundingBox();
  assert.ok(bounds&&bounds.y>=0&&bounds.y+bounds.height<=viewport.height+1);
  assert.ok(bounds.x>=0&&bounds.x+bounds.width<=viewport.width+1);
  assert.equal(await nav.locator('svg').count(),4);
  await nav.getByRole('button',{name:'IA Beta'}).click();
  await page.getByText('Prueba interna FP64',{exact:true}).waitFor();
  await page.getByText('Correcta',{exact:true}).waitFor();
  await nav.getByRole('button',{name:'Aprendizaje'}).click();
  await page.getByText('Historial',{exact:true}).waitFor();
  await page.evaluate(()=>window.scrollTo(0,document.body.scrollHeight));
  const after=await nav.boundingBox();assert.ok(after&&Math.abs(after.y-bounds.y)<1);
  await page.emulateMedia({reducedMotion:'reduce'});
  await nav.getByRole('button',{name:'Resumen'}).click();
  assert.equal(await page.locator('.aoi-content').evaluate(e=>getComputedStyle(e).animationName),'none');
  assert.deepEqual(errors,[]);
  await page.close();
 }
 console.log('Chromium mobile and desktop: fixed navigation, four icons, AI state, transitions and reduced motion passed');
}finally{if(browser)await browser.close();await new Promise(resolve=>server.close(resolve));}
