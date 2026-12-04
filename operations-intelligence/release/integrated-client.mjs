import {mountOperationsDashboard} from './dashboard.mjs';
const root=document.getElementById('operations');
const dispose=mountOperationsDashboard(root,{readReport:async()=>{
 const r=await fetch('/api/operations-summary',{cache:'no-store',credentials:'same-origin',redirect:'error'});
 if(r.status===401){location.replace('/');throw Error('Session expired');}
 if(!r.ok)throw Error('No se pudo verificar la consulta');
 return r.json();
}});
window.addEventListener('pagehide',dispose,{once:true});
