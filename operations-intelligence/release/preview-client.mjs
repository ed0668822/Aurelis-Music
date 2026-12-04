import {mountOperationsDashboard} from './dashboard.mjs';
const login=document.getElementById('login'),input=document.getElementById('token'),root=document.getElementById('operations');
let dispose;
login.addEventListener('submit',event=>{
 event.preventDefault();const token=input.value;input.value='';if(!token)return;
 if(dispose)dispose();
 dispose=mountOperationsDashboard(root,{readReport:async()=>{
   const r=await fetch('/api/operations-summary',{headers:{Authorization:'Bearer '+token},cache:'no-store',credentials:'same-origin',redirect:'error'});
   if(!r.ok)throw Error('No se pudo verificar la consulta');
   return r.json();
 }});
});
window.addEventListener('pagehide',()=>dispose?.());
