// Four primary destinations; detailed legacy views remain intact behind local controls.
const compactGroups=[
 {name:'Resumen',icon:'Resumen',tabs:[['Resumen','Inicio']]},
 {name:'Actividad',icon:'Usuarios',tabs:[['Usuarios','Usuarios'],['Escuchar juntos','Salas'],['Analytics','Historial']]},
 {name:'Inteligencia',icon:'IA operativa',tabs:[['IA operativa','IA operativa'],['Intelligence','IA musical']]},
 {name:'Sistema',icon:'Servicios',tabs:[['Servicios','Servicios'],['Comunicaciones','Conexiones'],['GitHub','Versiones'],['Seguridad','Seguridad'],['Configuración','Ajustes'],['Control remoto','Control remoto']]}
];
const compactLast=Object.create(null);
function compactGroup(t){return compactGroups.find(g=>g.tabs.some(x=>x[0]===t))||compactGroups[0];}
function compactTitle(t){const g=compactGroup(t);return g.name==='Resumen'?'Resumen':g.name+' · '+(g.tabs.find(x=>x[0]===t)?.[1]||t);}
function compactNavigate(t){Array.from($('nav').children).find(b=>b.dataset.tab===t)?.click();}
function compactNavInit(){
 for(const g of compactGroups){
  const b=btn('',()=>{const t=compactLast[g.name]||g.tabs[0][0];compactNavigate(t);});
  b.type='button';b.dataset.group=g.name;b.append(navIcon(g.icon),el('span',g.name));
  $('nav').append(b);
 }
}
function compactNavSync(){
 const g=compactGroup(tab);compactLast[g.name]=tab;
 for(const b of $('nav').children){if(!b.dataset.group)continue;const chosen=b.dataset.group===g.name;b.classList.toggle('active',chosen);if(chosen)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current');}
}
function compactSubnav(){
 const g=compactGroup(tab);if(g.tabs.length===1)return null;
 const bar=el('div',null,'compact-subnav');bar.setAttribute('role','group');bar.setAttribute('aria-label','Opciones de '+g.name);
 for(const [t,label] of g.tabs){const b=btn(label,()=>compactNavigate(t));b.type='button';b.classList.toggle('active',tab===t);b.setAttribute('aria-pressed',String(tab===t));bar.append(b);}
 return bar;
}
function compactGo(label,t){const b=btn(label,()=>compactNavigate(t));b.className='compact-link';return b;}
function compactHeader(title,button){const n=el('div',null,'panelhead');n.append(el('h3',title));if(button)n.append(button);return n;}
function compactStat(title,value,detail){
 return add(el('article',null,'kpi compact-kpi'),el('div',title,'label'),el('div',fmt(value),'value'),el('div',detail||'','meta'));
}
function compactTrend(){
 const points=samples.filter(x=>Number.isFinite(x.v)&&x.v>=0).slice(-30);
 const card=el('section',null,'panel compact-chart');
 card.append(compactHeader('Actividad reciente',compactGo('Ver usuarios','Usuarios')));
 if(points.length<2){card.append(el('p',points.length?'Una lectura disponible; esperando más datos.':'Esperando lecturas de actividad.','compact-empty'));if(points.length)card.append(el('strong',fmt(points[0].v)+' sesiones','compact-chart-number'));return card;}
 const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');svg.setAttribute('viewBox','0 0 320 92');svg.setAttribute('role','img');svg.setAttribute('aria-label','Sesiones recientes: '+points.map(x=>fmt(x.v)).join(', '));svg.classList.add('compact-spark');
 const max=Math.max(1,...points.map(p=>p.v)),xy=points.map((p,i)=>[6+i*308/(points.length-1),84-76*p.v/max]);
 const make=(tag,attrs)=>{const x=document.createElementNS(svg.namespaceURI,tag);for(const [k,v] of Object.entries(attrs))x.setAttribute(k,String(v));return x;};
 for(const y of [8,46,84])svg.append(make('line',{x1:6,x2:314,y1:y,y2:y,class:'compact-gridline'}));
 const line=xy.map(p=>p.join(',')).join(' ');svg.append(make('polygon',{points:'6,84 '+line+' 314,84',class:'compact-fill'}),make('polyline',{points:line,class:'compact-line'}),make('circle',{cx:xy.at(-1)[0],cy:xy.at(-1)[1],r:3,class:'compact-point'}));
 card.append(add(el('div',null,'compact-chart-total'),el('strong',fmt(points.at(-1).v),'compact-chart-number'),el('span','sesiones · última lectura','mini')),svg,add(el('div',null,'compact-chart-axis'),el('span',new Date(points[0].t).toLocaleTimeString('es-SV',{hour:'2-digit',minute:'2-digit'}),'mini'),el('span',new Date(points.at(-1).t).toLocaleTimeString('es-SV',{hour:'2-digit',minute:'2-digit'}),'mini')));
 return card;
}
function compactHealth(){
 const s=health(),card=el('section',null,'panel compact-health');card.append(compactHeader('Estado del sistema',compactGo('Ver sistema','Servicios')));
 if(!data||!s.total){card.append(el('p','Todavía no hay una lectura confirmada.','compact-empty'));return card;}
 const counts=[['Correctos',s.ok,'good'],['Con error',s.error,'bad'],['Por comprobar',Math.max(0,s.total-s.ok-s.error),'pending']];
 const bar=el('div',null,'compact-health-bar');bar.setAttribute('role','img');bar.setAttribute('aria-label',counts.map(x=>x[0]+': '+x[1]).join(', '));
 for(const [label,n,cls] of counts)if(n){const x=el('span',null,cls);x.style.flexGrow=String(n);bar.append(x);}
 card.append(add(el('div',null,'compact-chart-total'),el('strong',fmt(s.ok)+' / '+fmt(s.total),'compact-chart-number'),el('span','fuentes correctas','mini')),bar);
 const legends=el('div',null,'compact-health-legend');for(const [label,n,cls] of counts)legends.append(add(el('div',null,'compact-legend-row'),add(el('span'),el('i',null,'compact-dot '+cls),el('span',label)),el('strong',fmt(n))));
 card.append(legends);return card;
}
function compactAI(){
 const report=reportStatus(),current=report.current?report.l:null,o=operationTotals(current),a=aoiStatus();
 return panel('Inteligencia artificial',add(el('div',null,'compact-ai-row'),add(el('div'),el('strong','IA de música'),el('span',report.current?'Reportes recientes':report.l?'Último reporte anterior':'Sin reportes confirmados','mini')),el('span',report.label,'status '+(report.current?'ok':aiReportError?'unavailable':report.l?'stale':'pending')),compactGo('Ver','Intelligence')),
  add(el('div',null,'compact-ai-row'),add(el('div'),el('strong','IA del sistema'),el('span','Beta · supervisión administrativa','mini')),el('span',a.label,'status '+a.cls),compactGo('Ver','IA operativa')),
  ...(current?[add(el('div',null,'compact-ai-metrics'),compactStat('IA activada',current.devices?.enabled,'Dispositivos que reportan'),compactStat('Operaciones correctas',o?.success,'Último intervalo'))]:[]));
}
function accountStats(){
 const d=currentPresence();
 const valid=d?.historicalAccountsScope==='observed_opt_in'&&Number.isSafeInteger(d.historicalAccountsEstimate)&&d.historicalAccountsEstimate>=0;
 return {total:valid?d.historicalAccountsEstimate:null,active:d?.activeUniqueAccounts??null,signedIn:d?.activeSignedInInstallations??null,since:valid?d.historicalAccountsSince:null,error:valid?d.historicalAccountsRelativeError:null};
}
function compactAccountsSection(){
 const a=accountStats(),since=a.since?new Date(a.since).toLocaleDateString('es-SV'):'';
 return panel('Usuarios con cuenta',grid(compactStat('Cuentas totales observadas',a.total,since?'Estimación desde '+since:'Historial todavía no disponible'),compactStat('Cuentas activas',a.active,'Cuentas únicas conectadas'),compactStat('Instalaciones con sesión',a.signedIn,'Puede incluir varios dispositivos por cuenta')),el('p','El total cuenta cuentas observadas con estadísticas activadas, no todas las cuentas registradas. No se guardan nombres ni correos.','mini'));
}
function compactOverview(){
 const p=svc('presence')?.status==='ok'?m('presence'):{},r=totals('rooms'),s=health();
 const accounts=accountStats();
 const metrics=add(el('div',null,'grid compact-overview-grid'),compactStat('Cuentas totales observadas',accounts.total,accounts.since?'Desde '+new Date(accounts.since).toLocaleDateString('es-SV'):'Historial pendiente'),compactStat('Cuentas activas',accounts.active,'Cuentas únicas conectadas'),compactStat('Sesiones activas',p.sessions,'Ahora · no personas únicas'),compactStat('Instalaciones',p.historical,p.historicalComplete===false?'Estimación parcial':'Total histórico estimado'),compactStat('Salas activas',r.v,r.v==null?'Sin lectura':r.d),compactStat('Incidencias',data?s.error:null,'Fuentes con error'));
 return [metrics,add(el('div',null,'compact-visual-grid'),compactTrend(),compactHealth()),compactAI()];
}
function compactDetails(title,nodes){
 const details=el('details',null,'panel compact-details');details.append(el('summary',title),add(el('div',null,'compact-detail-body'),...nodes));return details;
}
