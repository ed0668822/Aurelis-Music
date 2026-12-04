// Dependency-free equivalent to PyTorch FP64 Linear/GRU. No Float32Array conversions.
export const PARAMETER_COUNT=19778;
export const WEIGHT_SIZES=Object.freeze({
 'encoder1.weight':64*40,'encoder1.bias':64,'encoder2.weight':16*64,'encoder2.bias':16,
 'decoder1.weight':64*16,'decoder1.bias':64,'decoder2.weight':40*64,'decoder2.bias':40,
 'gru.weight_ih_l0':3*46*40,'gru.weight_hh_l0':3*46*46,'gru.bias_ih_l0':3*46,'gru.bias_hh_l0':3*46,
 'head.weight':6*46,'head.bias':6
});
function vector(x,len){if((!Array.isArray(x)&&!(x instanceof Float64Array))||x.length!==len||!Array.from(x).every(Number.isFinite))throw Error('Invalid FP64 vector');return Float64Array.from(x);}
function linear(x,w,b,output){const y=new Float64Array(output);for(let j=0;j<output;j++){let s=b[j];for(let i=0;i<x.length;i++)s+=w[j*x.length+i]*x[i];y[j]=s;}return y;}
const relu=x=>x.map(v=>Math.max(0,v));
const sigmoid=x=>x>=0?1/(1+Math.exp(-x)):Math.exp(x)/(1+Math.exp(x));
export function createFP64Model(manifest){
 if(manifest?.architectureVersion!==1||manifest.precision!=='FP64'||manifest.parameterCount!==PARAMETER_COUNT||!manifest.weights)throw Error('Invalid model manifest');
 if(Object.keys(manifest.weights).length!==Object.keys(WEIGHT_SIZES).length)throw Error('Unexpected weights');
 const w=Object.fromEntries(Object.entries(WEIGHT_SIZES).map(([k,n])=>[k,vector(manifest.weights[k],n)]));
 if(Object.values(w).reduce((s,x)=>s+x.length,0)!==PARAMETER_COUNT)throw Error('Parameter count mismatch');
 const layer=(x,k,n)=>linear(x,w[k+'.weight'],w[k+'.bias'],n);
 function reconstruct(input){
   const x=vector(input,40);const z=layer(relu(layer(x,'encoder1',64)),'encoder2',16);
   return layer(relu(layer(z,'decoder1',64)),'decoder2',40);
 }
 function predict(sequence,initialHidden=new Float64Array(46)){
   if(!Array.isArray(sequence)||sequence.length<1||sequence.length>288)throw Error('Invalid sequence length');
   let h=vector(initialHidden,46);
   for(const item of sequence){
     const x=vector(item,40);
     const a=linear(x,w['gru.weight_ih_l0'],w['gru.bias_ih_l0'],138);
     const b=linear(h,w['gru.weight_hh_l0'],w['gru.bias_hh_l0'],138);
     const next=new Float64Array(46);
     for(let i=0;i<46;i++){
       const r=sigmoid(a[i]+b[i]),z=sigmoid(a[i+46]+b[i+46]),n=Math.tanh(a[i+92]+r*b[i+92]);
       next[i]=(1-z)*n+z*h[i];
     }
     h=next;
   }
   return {prediction:layer(h,'head',6),hidden:h};
 }
 return {reconstruct,predict,precision:'FP64',parameterCount:PARAMETER_COUNT};
}
