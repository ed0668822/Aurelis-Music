// Native Control Center extension. App.js supplies the existing DOM helpers and session state.
let aoiData=null,aoiBusy=false,aoiError='',aoiLastAttempt=0,aoiGeneration=-1,aoiViewModel=null;
const aoiTab='IA operativa';
function resetAOI(){aoiData=null;aoiBusy=false;aoiError='';aoiLastAttempt=0;aoiGeneration=-1;}
function aoiStatus(){
 if(aoiBusy&&!aoiData)return {label:'Comprobando',cls:'pending'};
 if(aoiError)return {label:'Error de consulta',cls:'unavailable'};
 const model=aoiData?.model;
 if(!model)return {label:'Sin verificar',cls:'neutral'};
 return {label:model.status,cls:model.mode==='neural'?'ok':model.mode==='error'?'unavailable':model.mode==='unknown'?'neutral':'pending'};
}
function aoiBadge(){
 const s=aoiStatus();return add(el('span',null,'aoi-native-badges'),el('span',s.label,'status '+s.cls),el('span','Beta','aoi-native-beta'));
}
function aoiOverview(){
 return panel('Aurelis Operations Intelligence',add(el('div',null,'row'),aoiBadge(),btn('Abrir IA operativa',()=>Array.from($('nav').children).find(b=>b.dataset.tab===aoiTab)?.click())),el('p',aoiData?.model?.explanation||'Motor administrativo FP64 · estado pendiente de consulta.'));
}
function aoiNativeView(){
 const v=aoiData,model=v?.model,learning=v?.learning;
 const header=panel('Aurelis Operations Intelligence',add(el('div',null,'row'),aoiBadge(),btn(aoiBusy?'Consultando…':'Actualizar IA',()=>loadOperationsIntelligence(true))),el('p',model?.explanation||'Diagnósticos operativos y predicciones cuando exista un modelo aprobado.'),el('p',aoiError||model?.reason||'Esperando datos del servidor.','mini'));
 const runtime=model?.runtimeState==='passed'?'Correcta':model?.runtimeState==='failed'?'Fallida':'Sin verificar';
 const values=grid(kpi('Parámetros',19778,'FP64 · Autoencoder + GRU'),kpi('Prueba interna FP64',runtime,'Prueba sintética, no entrenamiento'),kpi('Tiempo de prueba',model?.runtimeDurationMs==null?null:fmt(model.runtimeDurationMs)+' ms'),kpi('Ventanas históricas',learning?.windows,'Mínimo: 6.912'));
 const indicatorGrid=grid(...(v?.indicators||[]).map(x=>kpi(x.label,x.value==null?null:fmt(x.value)+(x.unit||''),x.note)));
 const conn=table('Conexiones',['Plataforma','Estado','Consultas'],(v?.connections||[]).map(x=>[x.name,x.state,fmt(x.available)+' / '+fmt(x.total)]));
 const predictions=table('Predicciones neuronales',['Indicador','Valor','Horizonte'],(model?.predictions||[]).map(x=>[x.feature,x.value,x.horizonMinutes+' min']));
 const anomalies=table('Desviaciones observadas',['Variable','Error de reconstrucción'],(model?.anomalies||[]).map(x=>[x.feature,x.error]));
 const alerts=table('Observaciones de las fuentes',['Fuente','Estado','Detalle'],(v?.alerts||[]).map(x=>[x.source,x.state,x.evidence]));
 const history=panel('Aprendizaje continuo',el('p',learning?.reason||'Historial no conectado'),el('p','La IA no sustituye modelos sin validación y firma independientes.','mini'));
 return [header,values,history,compactDetails('Ver indicadores y conexiones',[indicatorGrid,conn,alerts]),compactDetails('Predicciones y detalles del modelo',[predictions,anomalies])];
}
async function loadOperationsIntelligence(force=false){
 if(!active||document.hidden||(!force&&paused)||!['Resumen',aoiTab].includes(tab))return;
 if(aoiGeneration!==generation){resetAOI();aoiGeneration=generation;}
 if(aoiBusy||(!force&&Date.now()-aoiLastAttempt<300000))return;
 const g=generation;aoiLastAttempt=Date.now();aoiBusy=true;aoiError='';
 try{
  const r=await fetch('/api/operations-summary',{cache:'no-store',credentials:'same-origin',signal:AbortSignal.timeout(30000)});
  if(g!==generation||!active)return;
  if(r.status===401){locked('Sesión caducada.');return;}
  if(!r.ok)throw Error('No se pudo actualizar la IA (HTTP '+r.status+').');
  const raw=await r.json();if(raw.schemaVersion!==1)throw Error('Respuesta de IA inválida.');
  if(!aoiViewModel)aoiViewModel=(await import('/operations/view-model.mjs')).buildDashboard;
  if(g!==generation||!active)return;
  aoiData=aoiViewModel(raw);
 }catch(e){if(g===generation&&active){aoiError='No se pudo verificar el estado actual de la IA.';if(aoiData){aoiData={...aoiData,stale:true,model:{...aoiData.model,mode:'stale',status:'Lectura obsoleta',predictions:[],anomalies:[]}};}}}
 finally{if(g===generation){aoiBusy=false;if(active&&['Resumen',aoiTab].includes(tab))draw();}}
}
function aoiScrollNav(){
 const nav=$('nav'),selected=Array.from(nav.children).find(b=>b.dataset.tab===tab);
 if(!selected)return;const nr=nav.getBoundingClientRect(),br=selected.getBoundingClientRect();
 if(br.left<nr.left||br.right>nr.right)nav.scrollTo({left:nav.scrollLeft+br.left-nr.left-(nr.width-br.width)/2,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});
}
