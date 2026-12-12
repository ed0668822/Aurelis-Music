// Pure view model. All inputs are server-side aggregate reports, never credentials.
const num=x=>typeof x==='number'&&Number.isFinite(x)&&x>=0?x:null;
const arr=x=>Array.isArray(x)?x:[];
const entry=(r,n,p)=>arr(r).find(x=>x.name===n&&(!p||x.platform===p)&&x.state==='available')?.data;
const labels={cloudflare_primary:'Cloudflare principal',cloudflare_rooms:'Cloudflare · Escuchar juntos',render:'Render',github:'GitHub',vercel:'Vercel'};
const states={available:'Disponible',scope_unverified:'Permisos sin confirmar',permission_denied:'Permiso insuficiente',credential_missing:'Falta credencial',configuration_missing:'Configuración incompleta',unauthorized:'Credencial inválida',resource_unverified:'Recurso sin verificar',rate_limited:'Límite de solicitudes',no_data:'Sin muestras',connection_incomplete:'Conexión incompleta',unavailable:'No disponible',provider_error:'Error del proveedor',stale_or_invalid:'Datos obsoletos o inválidos',query_rejected:'Consulta rechazada'};
export function buildDashboard(report){
  const core=arr(report?.results),extra=arr(report?.operational?.results);
  const p=entry(extra,'presence.aggregate'),rooms=report?.operational?.roomTotals,cf=entry(extra,'cloudflare_primary.analytics');
  const v=entry(core,'deployments','vercel');
  const intelligence=report?.intelligence;
  const verified=intelligence?.mode==='neural'&&intelligence?.validated===true&&!report?.stale;
  const runtime=intelligence?.runtime;
  const reasonLabels={model_disabled:'Modelo neuronal desactivado',model_not_approved:'Sin modelo aprobado',model_or_history_not_connected:'Modelo o historial no conectado',insufficient_history:'Historial insuficiente',insufficient_feature_coverage:'Datos insuficientes',history_gap_or_low_coverage:'Historial incompleto',model_or_history_unavailable:'Modelo o historial no disponible',inference_or_history_invalid:'Error de inferencia o historial',runtime_self_test_failed:'Prueba FP64 fallida'};
  const mode=!report?'unknown':report.stale?'stale':runtime?.state==='failed'?'error':verified?'neural':intelligence?.mode==='statistical'?'statistical':'unknown';
  const modeLabels={unknown:'Sin verificar',stale:'Lectura obsoleta',error:'Error del motor',neural:'IA neuronal activa',statistical:'Modo estadístico'};
  const connections=arr(report?.connections).map(c=>({name:labels[c.platform]||'Servicio',available:num(c.available),total:num(c.total),state:!c.configured?'Falta credencial':!c.readOnlyConfirmed?'Permisos sin confirmar':c.available===c.total&&c.total>0?'Disponible':c.available>0?'Parcial':'Sin verificar'}));
  return {observedAt:typeof report?.observedAt==='string'?report.observedAt:null,stale:report?.stale===true,
    summary:typeof report?.summary==='string'?report.summary:'No hay un resumen verificado.',
    indicators:[
      {label:'Sesiones activas',value:num(p?.activeSessions),unit:'',note:'Sesiones, no personas únicas'},
      {label:'Cuentas activas',value:num(p?.activeUniqueAccounts),unit:'',note:'No equivale a cuentas registradas'},
      {label:'Instalaciones históricas',value:p?.historicalInstallationsComplete===true?num(p.historicalInstallationsEstimate):null,unit:'',note:'Estimación'},
      {label:'Salas activas',value:num(rooms?.activeRooms),unit:'',note:rooms?.complete===true?'Ambos proveedores':'Subtotal o sin datos'},
      {label:'Errores de Cloudflare',value:num(cf?.errors),unit:'',note:'Ventana consultada'},
      {label:'Despliegues listos',value:num(v?.ready),unit:'',note:'Muestra reciente'},
      {label:'CPU Render',value:num(entry(core,'cpu','render')?.value),unit:' núcleos',note:'Última muestra'},
      {label:'RAM Render',value:num(entry(core,'memory','render')?.value)===null?null:entry(core,'memory','render').value/1048576,unit:' MiB',note:'Última muestra'}
    ],connections,
    sources:[...core,...extra].map(r=>({name:String(r.name||'Fuente'),state:states[r.state]||'Sin verificar'})),
    alerts:arr(report?.alerts).slice(0,40).map(a=>({source:String(a.source||'Fuente'),state:states[a.state]||'Revisar',evidence:String(a.evidence||'Sin detalle')})),
    model:{status:modeLabels[mode],mode,verified,parameters:19778,precision:'FP64',reason:reasonLabels[intelligence?.reason]||'Sin diagnóstico adicional',runtimeState:runtime?.state==='passed'?'passed':runtime?.state==='failed'?'failed':'unknown',runtimeCheckedAt:typeof runtime?.checkedAt==='string'?runtime.checkedAt:null,runtimeDurationMs:num(runtime?.durationMs),
      explanation:typeof intelligence?.explanation==='string'?intelligence.explanation:'Modelo real aún no aprobado.',
      predictions:verified?arr(intelligence.predictions).filter(x=>num(x.value)!==null).map(x=>({feature:String(x.feature),value:x.value,horizonMinutes:x.horizonMinutes})):[],
      anomalies:verified?arr(intelligence.anomalies).map(x=>({feature:String(x.feature),error:num(x.error)})):[]},
    learning:report?.learning&&typeof report.learning==='object'?{state:String(report.learning.state||'unavailable'),windows:num(report.learning.windows),requiredWindows:6912,reason:String(report.learning.reason||'')}: {state:'unavailable',windows:null,requiredWindows:6912,reason:'Historial no conectado'}
  };
}
