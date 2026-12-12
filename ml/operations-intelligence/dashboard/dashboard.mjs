// Mount only inside the existing authenticated control center, with its authenticated fetch adapter.
import {buildDashboard} from './view-model.mjs';
const tabs=[['overview','Resumen','M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z'],['connections','Conexiones','M12 3v6 M5 15v-3h14v3 M12 9v3 M2 15h6v6H2z M16 15h6v6h-6z'],['intelligence','IA','M9 3a3 3 0 0 0-3 3v1a4 4 0 0 0-2 7 4 4 0 0 0 3 6h2l3-3V6l-3-3 M15 3a3 3 0 0 1 3 3v1a4 4 0 0 1 2 7 4 4 0 0 1-3 6h-2l-3-3 M7 10l2 2 M17 10l-2 2'],['learning','Aprendizaje','M3 3v18h18 M6 16l5-5 4 3 6-8']];
const format=new Intl.NumberFormat('es-SV',{maximumFractionDigits:2});
const value=(n,u='')=>n===null?'—':format.format(n)+u;
export function mountOperationsDashboard(root,{readReport,refreshMs=300000}={}){
  if(!root?.ownerDocument||typeof readReport!=='function'||!Number.isFinite(refreshMs)||refreshMs<300000)throw Error('Authenticated dashboard adapter required');
  const doc=root.ownerDocument;let active='overview',report=null,busy=false,disposed=false,error=false,animate=true;
  root.classList.add('aoi-dashboard');
  const el=(tag,text,cls)=>{const e=doc.createElement(tag);if(text!==undefined)e.textContent=String(text);if(cls)e.className=cls;return e;};
  const card=(title,content,note)=>{const c=el('section',undefined,'aoi-card');c.append(el('h3',title),el('p',content,'aoi-value'));if(note)c.append(el('small',note));return c;};
  const list=(items,fn)=>{const ul=el('ul',undefined,'aoi-list');for(const item of items){const li=el('li');fn(li,item);ul.append(li);}return ul;};
  const icon=path=>{const ns='http://www.w3.org/2000/svg',svg=doc.createElementNS(ns,'svg'),p=doc.createElementNS(ns,'path');svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('aria-hidden','true');p.setAttribute('d',path);p.setAttribute('fill','none');p.setAttribute('stroke','currentColor');p.setAttribute('stroke-width','1.7');p.setAttribute('stroke-linejoin','round');p.setAttribute('stroke-linecap','round');svg.append(p);return svg;};
  const aiStatus=vm=>{const c=el('div',undefined,'aoi-ai-status');c.dataset.mode=busy?'unknown':error?'error':vm.model.mode;const dot=el('span',undefined,'aoi-status-dot');dot.setAttribute('aria-hidden','true');c.append(dot,el('span',busy?'Comprobando IA…':error?'Consulta fallida':vm.model.status),el('span','Beta','aoi-beta'));c.setAttribute('role','status');return c;};
  function render(){
    if(disposed)return;
    const vm=buildDashboard(report),header=el('header',undefined,'aoi-header');
    const heading=el('div');heading.append(el('small','CENTRO DE OPERACIONES'),el('h2','Aurelis Operations Intelligence'),el('p','19.778 parámetros FP64'),aiStatus(vm));header.append(heading);
    const refresh=el('button',busy?'Consultando…':'Actualizar','aoi-action');refresh.type='button';refresh.disabled=busy;refresh.addEventListener('click',load);header.append(refresh);
    const status=el('p',error?'No se pudo actualizar. '+(report?'Se conserva la lectura anterior.':'No hay datos.'):busy?'Consultando fuentes…':vm.stale?'Lectura obsoleta · '+(vm.observedAt||''):vm.observedAt?'Lectura: '+new Date(vm.observedAt).toLocaleString('es-SV'):'Sin lectura verificada','aoi-status');status.setAttribute('role','status');
    const panel=el('section',undefined,'aoi-content'+(animate?' aoi-enter':''));panel.id='aoi-content';animate=false;
    if(active==='overview'){
      const summary=el('section',undefined,'aoi-card aoi-summary');summary.append(el('small','RESUMEN OPERATIVO'),el('h3',vm.model.status),el('p',vm.summary),el('small',vm.model.explanation));panel.append(summary);
      const grid=el('div',undefined,'aoi-grid');vm.indicators.forEach(x=>grid.append(card(x.label,value(x.value,x.unit),x.note)));panel.append(grid);
      if(vm.alerts.length){panel.append(el('h3','Requiere atención'),list(vm.alerts,(li,x)=>li.append(el('strong',x.source+' · '+x.state),el('small',x.evidence))));}
    }else if(active==='connections'){
      panel.append(el('h3','Conexiones de solo lectura'),list(vm.connections,(li,x)=>li.append(el('strong',x.name),el('span',x.state+' · '+value(x.available)+' / '+value(x.total)))));
      panel.append(el('h3','Fuentes de datos'),list(vm.sources,(li,x)=>li.append(el('strong',x.name),el('span',x.state))));
    }else if(active==='intelligence'){
      panel.append(card('Motor',vm.model.status,vm.model.reason+' · '+vm.model.explanation),card('Prueba interna FP64',vm.model.runtimeState==='passed'?'Correcta':vm.model.runtimeState==='failed'?'Fallida':'Sin verificar',vm.model.runtimeCheckedAt?'Última prueba: '+new Date(vm.model.runtimeCheckedAt).toLocaleString('es-SV'):'No se ha recibido una prueba del servidor'),card('Tiempo de prueba',value(vm.model.runtimeDurationMs,' ms'),'Prueba sintética de ejecución, no rendimiento del modelo entrenado'),card('Arquitectura',format.format(vm.model.parameters)+' · FP64','Autoencoder y GRU'));
      panel.append(el('h3','Predicciones'),vm.model.predictions.length?list(vm.model.predictions,(li,x)=>li.append(el('strong',x.feature),el('span',value(x.value)+' · '+x.horizonMinutes+' min'))):el('p','No hay predicciones neuronales aprobadas.'));
      if(vm.model.anomalies.length)panel.append(el('h3','Desviaciones observadas'),list(vm.model.anomalies,(li,x)=>li.append(el('strong',x.feature),el('span',value(x.error)))));
    }else{
      panel.append(card('Historial',value(vm.learning.windows)+' / 6.912','Ventanas verificadas, no porcentaje de aprendizaje'),card('Estado',vm.learning.state,vm.learning.reason));
      const progress=el('progress');progress.max=vm.learning.requiredWindows;progress.value=Math.min(vm.learning.windows??0,progress.max);progress.setAttribute('aria-label','Ventanas disponibles frente al mínimo de entrenamiento');panel.append(progress);
      panel.append(el('p','La publicación de nuevas versiones exige evaluación y firma independientes. El modelo activo no cambia automáticamente.'));
    }
    const nav=el('nav',undefined,'aoi-nav');nav.setAttribute('aria-label','Aurelis Operations Intelligence');
    for(const [id,label,path] of tabs){const b=el('button');b.append(icon(path),el('span',label));if(id==='intelligence'){const badge=el('span','Beta','aoi-nav-beta');b.append(badge);}b.type='button';b.setAttribute('aria-controls','aoi-content');if(id===active)b.setAttribute('aria-current','page');b.addEventListener('click',()=>{if(active!==id){active=id;animate=true;render();}root.querySelector('[aria-current=page]')?.focus();});nav.append(b);}
    root.replaceChildren(header,status,panel,nav);
  }
  async function load(){if(busy||disposed)return;busy=true;render();try{const r=await readReport();if(!r||r.schemaVersion!==1)throw Error('Invalid report');report=r;error=false;}catch{error=true;if(report)report={...report,stale:true};}finally{busy=false;render();}}
  const timer=setInterval(()=>{if(doc.visibilityState!=='hidden')load();},refreshMs);
  render();void load();
  return ()=>{disposed=true;clearInterval(timer);root.replaceChildren();root.classList.remove('aoi-dashboard');};
}
