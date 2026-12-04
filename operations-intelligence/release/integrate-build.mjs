import {readFileSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {execFileSync} from 'node:child_process';
function original(path,sha){
 const b=readFileSync(path);
 if(createHash('sha1').update(b).digest('hex')!==sha)throw Error('Original identity mismatch: '+path);
 return b.toString('utf8');
}
function replaceOnce(text,from,to){
 if(text.split(from).length!==2)throw Error('Unexpected original app contract: '+from.slice(0,100));
 return text.replace(from,()=>to);
}
const html=original('public/index.html','504d132d2b37640d5010554be8e27e59e723b353');
let app=original('public/app.js','18275165ebdaffcd213a1ccbae264c947809167d');
const native=readFileSync('operations-intelligence/release/native-panel.js','utf8');
const compact=readFileSync('operations-intelligence/release/compact-panel.js','utf8');
app=replaceOnce(app,"['Intelligence','◇'],['Control remoto','↗']","['Intelligence','◇'],['IA operativa','✦'],['Control remoto','↗']");
app=replaceOnce(app,"'Intelligence':'M12 2v20","'IA operativa':'M12 3v18 M9 3a3 3 0 0 0-3 3v1a4 4 0 0 0-2 7 4 4 0 0 0 3 6h2l3-3 M15 3a3 3 0 0 1 3 3v1a4 4 0 0 1 2 7 4 4 0 0 1-3 6h-2l-3-3','Intelligence':'M12 2v20");
app=replaceOnce(app,"if(tab==='Resumen'){c.append(...overviewView())}else if(tab==='Usuarios')","if(tab==='Resumen'){c.append(...compactOverview())}else if(tab===aoiTab){c.append(...aoiNativeView())}else if(tab==='Usuarios')");
app=replaceOnce(app,"c.classList.add('enter')}let p=m('presence')","c.classList.add('enter')}let p=m('presence')");
app=replaceOnce(app,"function locked(msg=''){active=false;generation++;","function locked(msg=''){active=false;generation++;resetAOI();");
app=replaceOnce(app,"data=d;if(['Resumen','Intelligence'].includes(tab))","data=d;if(['Resumen',aoiTab].includes(tab))void loadOperationsIntelligence();if(['Resumen','Intelligence'].includes(tab))");
app=replaceOnce(app,"query='';draw(true);if(t==='Usuarios')","query='';draw(true);if(['Resumen',aoiTab].includes(t))void loadOperationsIntelligence();if(t==='Usuarios')");
app=replaceOnce(app,"b.dataset.tab=t;b.append(navIcon(t),el('span',t));$('nav').append(b)","b.dataset.tab=t;b.append(navIcon(t),el('span',t==='Intelligence'?'IA musical':t));if(t===aoiTab)b.append(el('small','Beta','aoi-native-nav-beta'));$('nav').append(b)");
app=replaceOnce(app,"tab='Resumen';$('gate').hidden=true;$('app').hidden=false;draw(true);await load(false)","tab=new URLSearchParams(location.search).get('section')==='operations'?aoiTab:'Resumen';$('gate').hidden=true;$('app').hidden=false;draw(true);void loadOperationsIntelligence();await load(false)");
app=replaceOnce(app,"$('refresh').onclick=()=>load(false);","$('refresh').onclick=()=>{if(['Resumen',aoiTab].includes(tab))void loadOperationsIntelligence(true);return load(false)};");
app=replaceOnce(app,"$('heading').textContent=tab;for(let b of $('nav').children)","$('heading').textContent=compactTitle(tab);for(let b of $('nav').children)");
app=replaceOnce(app,"else b.removeAttribute('aria-current')} let c=$('content');","else b.removeAttribute('aria-current')}compactNavSync();let c=$('content');");
app=replaceOnce(app,"c.append(liveStrip());if(tab==='Resumen')","c.append(liveStrip());const local=compactSubnav();if(local)c.append(local);if(tab==='Resumen')");
app=replaceOnce(app,"$('nav').append(b)}$('login').onsubmit=","b.hidden=true;$('nav').append(b)}compactNavInit();$('login').onsubmit=");
app=replaceOnce(app,"active=false;generation++;resetAOI();","active=false;generation++;resetAOI();for(const k of Object.keys(compactLast))delete compactLast[k];");
app=replaceOnce(app,"c.append(count,userKpis(),h('Identidad y cobertura')","c.append(compactAccountsSection(),count,userKpis(),h('Identidad y cobertura')");
app=replaceOnce(app,"if(tab==='Usuarios')loadPresenceExtra();","if(['Resumen','Usuarios'].includes(tab))loadPresenceExtra();");
app=replaceOnce(app,"if(t==='Usuarios')loadPresenceExtra();","if(['Resumen','Usuarios'].includes(t))loadPresenceExtra();");
app=replaceOnce(app,"if(active&&tab==='Usuarios')draw();","if(active&&['Resumen','Usuarios'].includes(tab))draw();");
app=replaceOnce(app,"void loadOperationsIntelligence();await load(false)","void loadOperationsIntelligence();void loadPresenceExtra();await load(false)");
writeFileSync('public/app.js',native+'\n'+compact+'\n'+app);
execFileSync(process.execPath,['--check','public/app.js'],{stdio:'inherit'});
let next=replaceOnce(html,'initial-scale=1','initial-scale=1,viewport-fit=cover');
next=replaceOnce(next,'</head>','<link rel="stylesheet" href="/operations/main-link.css?v=4"></head>');
next=replaceOnce(next,'/app.js?v=1.5','/app.js?v=1.8-accounts');
writeFileSync('public/index.html',next);
console.log('Original identities verified; four compact destinations and native visual dashboard integrated');
