// Mount only inside the existing authenticated control center, with its authenticated fetch adapter.
import {buildDashboard} from './view-model.mjs';
const tabs=[['overview','Resumen'],['connections','Conexiones'],['intelligence','Inteligencia'],['learning','Aprendizaje']];
const format=new Intl.NumberFormat('es-SV',{maximumFractionDigits:2});
const value=(n,u='')=>n===null?'—':format.format(n)+u;
export function mountOperationsDashboard(root,{readReport,refreshMs=300000}={}){
  if(!root?.ownerDocument||typeof readReport!=='function'||!Number.isFinite(refreshMs)||refreshMs<300000)throw Error('Authenticated dashboard adapter required');
  const doc=root.ownerDocument;let active='overview',report=null,busy=false,disposed=false,error=false;
  root.classList.add('aoi-dashboard');
  const el=(tag,text,cls)=>{const e=doc.createElement(tag);if(text!==undefined)e.textContent=String(text);if(cls)e.className=cls;return e;};
  const card=(title,content,note)=>{const c=el('section',undefined,'aoi-card');c.append(el('h3',title),el('p',content,'aoi-value'));if(note)c.append(el('small',note));return c;};
  const list=(items,fn)=>{const ul=el('ul',undefined,'aoi-list');for(const item of items){const li=el('li');fn(li,item);ul.append(li);}return ul;};
  function render(){
    if(disposed)return;
    const vm=buildDashboard(report),header=el('header',undefined,'aoi-header');
    const heading=el('div');heading.append(el('small','CENTRO DE OPERACIONES'),el('h2','Aurelis Operations Intelligence'),el('p','Beta · 19.778 parámetros FP64'));header.append(heading);
    const refresh=el('button',busy?'Consultando…':'Actualizar','aoi-action');refresh.type='button';refresh.disabled=busy;refresh.addEventListener('click',load);header.append(refresh);
    const status=el('p',error?'No se pudo actualizar. '+(report?'Se conserva la lectura anterior.':'No hay datos.'):busy?'Consultando fuentes…':vm.stale?'Lectura obsoleta · '+(vm.observedAt||''):vm.observedAt?'Lectura: '+new Date(vm.observedAt).toLocaleString('es-SV'):'Sin lectura verificada','aoi-status');status.setAttribute('role','status');
    const panel=el('section',undefined,'aoi-content');panel.id='aoi-content';
    if(active==='overview'){
      const summary=el('section',undefined,'aoi-card aoi-summary');summary.append(el('small','RESUMEN OPERATIVO'),el('h3',vm.model.status),el('p',vm.summary),el('small',vm.model.explanation));panel.append(summary);
      const grid=el('div',undefined,'aoi-grid');vm.indicators.forEach(x=>grid.append(card(x.label,value(x.value,x.unit),x.note)));panel.append(grid);
      if(vm.alerts.length){panel.append(el('h3','Requiere atención'),list(vm.alerts,(li,x)=>li.append(el('strong',x.source+' · '+x.state),el('small',x.evidence))));}
    }else if(active==='connections'){
      panel.append(el('h3','Conexiones de solo lectura'),list(vm.connections,(li,x)=>li.append(el('strong',x.name),el('span',x.state+' · '+value(x.available)+' / '+value(x.total)))));
      panel.append(el('h3','Fuentes de datos'),list(vm.sources,(li,x)=>li.append(el('strong',x.name),el('span',x.state))));
    }else if(active==='intelligence'){
      panel.append(card('Motor',vm.model.status,vm.model.explanation),card('Arquitectura',format.format(vm.model.parameters)+' · FP64','Autoencoder y GRU'));
      panel.append(el('h3','Predicciones'),vm.model.predictions.length?list(vm.model.predictions,(li,x)=>li.append(el('strong',x.feature),el('span',value(x.value)+' · '+x.horizonMinutes+' min'))):el('p','No hay predicciones neuronales aprobadas.'));
      if(vm.model.anomalies.length)panel.append(el('h3','Desviaciones observadas'),list(vm.model.anomalies,(li,x)=>li.append(el('strong',x.feature),el('span',value(x.error)))));
    }else{
      panel.append(card('Historial',value(vm.learning.windows)+' / 6.912','Ventanas verificadas, no porcentaje de aprendizaje'),card('Estado',vm.learning.state,vm.learning.reason));
      const progress=el('progress');progress.max=vm.learning.requiredWindows;progress.value=Math.min(vm.learning.windows??0,progress.max);progress.setAttribute('aria-label','Ventanas disponibles frente al mínimo de entrenamiento');panel.append(progress);
      panel.append(el('p','La publicación de nuevas versiones exige evaluación y firma independientes. El modelo activo no cambia automáticamente.'));
    }
    const nav=el('nav',undefined,'aoi-nav');nav.setAttribute('aria-label','Aurelis Operations Intelligence');
    for(const [id,label] of tabs){const b=el('button',label);b.type='button';b.setAttribute('aria-controls','aoi-content');if(id===active)b.setAttribute('aria-current','page');b.addEventListener('click',()=>{active=id;render();root.querySelector('[aria-current=page]')?.focus();});nav.append(b);}
    root.replaceChildren(header,status,panel,nav);
  }
  async function load(){if(busy||disposed)return;busy=true;render();try{const r=await readReport();if(!r||r.schemaVersion!==1)throw Error('Invalid report');report=r;error=false;}catch{error=true;if(report)report={...report,stale:true};}finally{busy=false;render();}}
  const timer=setInterval(()=>{if(doc.visibilityState!=='hidden')load();},refreshMs);
  render();void load();
  return ()=>{disposed=true;clearInterval(timer);root.replaceChildren();root.classList.remove('aoi-dashboard');};
}
