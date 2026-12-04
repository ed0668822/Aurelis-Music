// Add an isolated link, without replacing the original nav or its event listeners.
function attach(){
 if(document.getElementById('aoi-main-link'))return;
 const nav=document.querySelector('nav.bottom-nav,nav.bottomNav,.bottom-nav,.bottomNav,nav[aria-label],nav');
 if(!nav)return;
 const link=document.createElement('a');
 link.id='aoi-main-link';link.href='/operations.html';link.className='aoi-main-link';
 link.setAttribute('aria-label','Aurelis Operations Intelligence Beta');
 const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
 svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('aria-hidden','true');
 const p=document.createElementNS('http://www.w3.org/2000/svg','path');p.setAttribute('d','M12 3v18M9 3a3 3 0 0 0-3 3v1a4 4 0 0 0-2 7 4 4 0 0 0 3 6h2l3-3M15 3a3 3 0 0 1 3 3v1a4 4 0 0 1 2 7 4 4 0 0 1-3 6h-2l-3-3');p.setAttribute('fill','none');p.setAttribute('stroke','currentColor');p.setAttribute('stroke-width','1.7');svg.append(p);
 const label=document.createElement('span');label.textContent='IA';const beta=document.createElement('small');beta.textContent='Beta';link.append(svg,label,beta);nav.append(link);
}
attach();
const observer=new MutationObserver(attach);observer.observe(document.body,{childList:true,subtree:true});
window.addEventListener('pagehide',()=>observer.disconnect(),{once:true});
