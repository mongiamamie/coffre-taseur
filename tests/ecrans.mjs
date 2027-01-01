// Test de l'interface avec un faux téléphone. Lancer : npm i && node ecrans.mjs
import puppeteer from 'puppeteer-core';import fs from 'fs';
fs.mkdirSync('out',{recursive:true});
const b=await puppeteer.launch({executablePath:process.env.CHROME||'/usr/bin/google-chrome',args:['--no-sandbox','--lang=fr-FR']});
let n=0;const errs=[],ok=(c,m)=>{console.log(c?'ok    ':'RATÉ  ',m);if(!c)n++};
const p=await b.newPage();p.on('pageerror',e=>errs.push(e.message));p.on('console',m=>{if(m.type()==='error')errs.push(m.text())});
await p.setViewport({width:390,height:800,deviceScaleFactor:2,hasTouch:true});
await p.evaluateOnNewDocument(()=>{
  Object.defineProperty(navigator,'language',{get:()=>'fr-FR'});
  const M=window.M=JSON.parse(sessionStorage.M||'{"exists":false,"open":false,"bio":true,"bioOn":false,"code":"","tries":0,"index":"","log":[]}');
  M.pending=[];M.files=[{name:'bulletin_paie_janvier.pdf',size:9,deletable:true}];
  const pic=(t,w=600,h=848)=>{const c=document.createElement('canvas');c.width=w;c.height=h;const x=c.getContext('2d');x.fillStyle='#fff';x.fillRect(0,0,w,h);x.fillStyle='#234';x.font='40px sans-serif';x.fillText(t,50,90);x.fillStyle='#ccd';for(let i=0;i<14;i++)x.fillRect(50,150+i*44,500-(i%4)*70,14);return c.toDataURL('image/jpeg').split(',')[1]};
  const keep=()=>sessionStorage.M=JSON.stringify(M),KEY='7K2M-9QXA-B4TN-0VWE-HJ63-RZ8P';let num=0;
  const H={boot:()=>({...M,ok:true,pending:M.pending.length,wait:0,delay:0}),prepare:()=>({ok:true,key:KEY}),
   create:a=>(M.exists=M.open=true,M.code=a.code,M.index=a.index,{ok:true}),
   unlock:a=>a.code===M.code?(M.open=true,M.tries=0,{ok:true}):(M.tries++,{why:'code',left:Math.max(0,5-M.tries),wait:M.tries>=5?30:0}),
   checkCode:a=>a.code===M.code?{ok:true}:{why:'code',left:4,wait:0},changeCode:a=>(M.code=a.code,{ok:true}),
   recover:a=>a.key.replace(/-/g,'')===KEY.replace(/-/g,'')?(M.open=true,{ok:true}):{why:'key'},resetCode:a=>(M.code=a.code,{ok:true}),
   lock:()=>{M.open=false;keep();location.reload()},index:()=>({ok:true,index:M.index}),saveIndex:a=>(M.index=a.index,{ok:true}),
   bioOn:()=>(M.bioOn=true,{ok:true}),bioOff:()=>(M.bioOn=false,{ok:true}),pick:()=>(M.pending=M.files,{}),pending:()=>({ok:true,files:M.pending}),dropPending:()=>(M.pending=[],{ok:true}),
   import:a=>M.pending[a.i].name.includes('gros')?{why:'big'}:{ok:true,id:(++num+'').padStart(32,'0'),size:184320,mime:M.pending[a.i].name.endsWith('pdf')?'application/pdf':M.pending[a.i].name.endsWith('jpg')?'image/jpeg':'application/zip',pages:3},
   thumb:()=>({ok:true,jpeg:pic('Document',360,500)}),open:a=>a.mime==='application/zip'?{ok:true,kind:'other'}:{ok:true,kind:a.mime==='application/pdf'?'pdf':'image',ratios:[1.414,1.414,1.414]},page:a=>({ok:true,jpeg:pic('Page '+(a.n+1))})};
  window.Android={call:(id,m,a)=>{M.log.push(m);setTimeout(()=>{const r=(H[m]||(()=>({ok:true})))(JSON.parse(a));keep();if(r)onReply(id,r)},5)}};
});
await p.goto('file://'+new URL('../app/src/main/assets/index.html',import.meta.url).pathname);
const wait=ms=>new Promise(r=>setTimeout(r,ms)),shot=s=>p.screenshot({path:`out/${s}.png`}),txt=()=>p.evaluate(()=>document.body.innerText);
const tap=async a=>{const s=`[data-a="${a}"]`;await p.waitForSelector(s);await p.evaluate(s=>{const l=[...document.querySelectorAll(s)];(l.find(e=>e.closest('#sheet'))||l[0]).click()},s);await wait(60)};
const code=async c=>{for(const k of c)await p.click(`[data-a="k:${k}"]`);await p.click('#okb');await wait(80)};
const has=async(s,m)=>ok((await txt()).includes(s),m);
await wait(100);await shot('01-bienvenue');await tap('new');await shot('02-code');
await code('123456');await has('Trop facile','code trop simple refusé');
await code('482915');await code('482916');await has('différents','codes différents refusés');
await code('482915');await code('482915');await has('7K2M','clé de secours affichée');await shot('03-cle');
await tap('ok');const g=+(await txt()).match(/groupe n° (\d)/)[1];await p.type('#f','AAAA');await tap('go');await has('pas le bon groupe','mauvais groupe refusé');ok(!(await p.evaluate(()=>M.exists)),'rien n’est créé avant la vérification');
await p.evaluate(()=>$('f').value='');await p.type('#f','7K2M-9QXA-B4TN-0VWE-HJ63-RZ8P'.split('-')[g-1].toLowerCase());await tap('go');await wait(100);
await has('Ouvrir avec l’empreinte','empreinte proposée');await shot('04-empreinte');await tap('y');await wait(50);await shot('05-accueil-vide');
await tap('add');await wait(80);ok(await p.$eval('[data-a="ty:pay"]',e=>e.getAttribute('aria-pressed'))==='true','type « fiche de paye » deviné');
await tap('np');await p.type('#pv','<img src=x onerror=alert(1)>Sarah');await tap('y');await wait(60);ok(!(await p.$('#app img')),'texte piégé affiché sans être exécuté');await shot('06-ranger');
await tap('go');await wait(120);await has('Supprimer l’original','suppression de l’original proposée');await shot('07-original');await tap('y');ok(await p.evaluate(()=>M.log.includes('deleteOriginal')&&M.log.lastIndexOf('saveIndex')<M.log.lastIndexOf('deleteOriginal')),'original supprimé seulement après enregistrement');
await tap('set');await tap('people');await tap('it:0');await tap('r');await p.evaluate(()=>$('pv').value='Sarah');await tap('y');await wait(50);await p.evaluate(()=>onBack());await p.evaluate(()=>onBack());
const add=async(f,type)=>{await p.evaluate(f=>{M.files=f},f);await tap('add');await wait(60);if(type)await tap('ty:'+type);await tap('go');await wait(120);await p.evaluate(()=>closeSheet())};
await add([{name:'Passeport Sarah.jpg',deletable:false}]);await add([{name:'permis.pdf'}]);await add([{name:'ordonnance mars.pdf'},{name:'archive.zip'}]);await add([{name:'gros.pdf'}]);await has('200 Mo','document trop lourd signalé');
ok(await p.evaluate(()=>JSON.parse(M.index).docs.length)===5,'cinq documents rangés');await wait(3700);await shot('08-accueil');
await p.type('#q','PASSÉPORT sarah');await wait(150);ok((await p.$$('[data-a^=doc]')).length===1,'recherche sans accents ni majuscules');await shot('09-recherche');
await p.evaluate(()=>{query='';home()});await tap('type:pay');await wait(150);await shot('10-type');await p.click('[data-a^=doc]');await wait(300);ok((await p.$$('.pg img')).length>0,'pages du PDF affichées');await shot('11-lecture');
const bx=await p.$eval('#pages',e=>{const r=e.getBoundingClientRect();return[r.left+150,r.top+200]});await p.mouse.click(...bx);await p.mouse.click(...bx);ok(await p.$eval('#sheetw',e=>e.offsetWidth)>900,'zoom par double toucher');await p.mouse.click(...bx);await wait(20);await p.mouse.click(...bx);
await tap('more');await shot('12-actions');await tap('e');await p.type('#nt','Prime incluse');await tap('go');await wait(100);ok(await p.evaluate(()=>M.index.includes('Prime incluse')),'note enregistrée');
await tap('more');await tap('d');await has('définitive','suppression confirmée avant');await tap('y');await wait(100);ok(await p.evaluate(()=>JSON.parse(M.index).docs.length)===4,'document supprimé');
await p.evaluate(()=>home());await tap('set');await shot('13-reglages');await tap('exp');await shot('14-export');await tap('y');await wait(80);ok(await p.evaluate(()=>!!JSON.parse(M.index).lastExport),'date de sauvegarde notée');
await tap('set');await tap('types');await tap('add');await p.type('#pv','Armoire à clés');await tap('y');await wait(60);await has('Armoire à clés','type personnalisé ajouté');await p.evaluate(()=>onBack());
await tap('code');await code('000000');await has('incorrect','ancien code vérifié');await code('482915');await wait(50);await code('739152');await code('739152');await wait(100);ok(await p.evaluate(()=>M.code)==='739152','code changé');
await wait(200);await p.evaluate(()=>{M.bioOn=false;home()});await tap('lock');await wait(300);await p.waitForSelector('.keys');await has('Entrez votre code','verrouillé');ok(!(await txt()).includes('Passeport'),'plus rien à l’écran après verrouillage');
for(let i=0;i<5;i++)await code('111111'.replace(/1$/,i));await has('Trop d’essais','attente après 5 erreurs');ok(await p.$eval('#okb',e=>e.disabled),'clavier bloqué pendant l’attente');await shot('15-attente');
await tap('link');await p.type('#f','7k2m 9qxa b4tn 0vwe hj63 rz8p'.replace(/ /g,'-').toUpperCase());await shot('16-secours');await tap('go');await wait(80);await code('582914');await code('582914');await wait(150);ok(await p.evaluate(()=>M.code)==='582914'&&!!(await p.$('#q')),'code oublié : nouveau code choisi');
ok(!errs.length,'aucune erreur '+errs.join(' | '));
await p.setViewport({width:320,height:560,deviceScaleFactor:2,hasTouch:true});await tap('lock');await wait(300);await p.waitForSelector('.keys');await shot('17-petit-ecran');ok(await p.evaluate(()=>document.documentElement.scrollWidth<=320),'petit écran sans débordement');
await b.close();process.exit(n?1:0);
