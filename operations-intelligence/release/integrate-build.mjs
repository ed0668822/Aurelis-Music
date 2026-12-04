import {readFileSync,writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
// Build-time additive patch. Fail if original file identity or closing element differs.
const path='public/index.html',original=readFileSync(path);
if(createHash('sha1').update(original).digest('hex')!=='504d132d2b37640d5010554be8e27e59e723b353')throw Error('Original index identity mismatch');
const html=original.toString('utf8');
if(!/<\/head>/i.test(html)||!/<\/body>/i.test(html)||html.includes('/operations/main-link.mjs'))throw Error('Unexpected original panel layout');
writeFileSync(path,html.replace(/<\/head>/i,'<link rel="stylesheet" href="/operations/main-link.css"></head>').replace(/<\/body>/i,'<script type="module" src="/operations/main-link.mjs"></script></body>'));
console.log('Original index verified; only additive navigation assets inserted');
