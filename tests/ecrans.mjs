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
   thumb:()=>({ok:true,jpeg:pic('Document',360,500)}),open:a=>a.mime==='application/zip'?{ok:true,kind:'other'}:{ok:true,kind:a.mime==='application/pdf'?'pdf':'image',ratios:[1.414,1.414,1.414]},read:a=>({ok:true,text:M.texts&&M.texts[a.id]||M.text||''}),texts:()=>({ok:true,texts:{}}),scan:()=>(M.shots=(M.shots||0)+1,{}),scanInfo:()=>({ok:true,count:M.shots||0}),scanView:a=>({ok:true,jpeg:pic('Scan '+(a.i+1)),corners:[.1,.1,.9,.1,.9,.9,.1,.9],clean:!!M.clean}),scanEdit:a=>{if(a.corners)M.corners=a.corners;if('clean'in a)M.clean=a.clean;if(a.remove)M.shots--;return{ok:true}},scanStore:()=>(M.shots=0,{ok:true,id:'f'.repeat(31)+(++num%10),size:250000,mime:'application/pdf',pages:2}),scanDrop:()=>(M.shots=0,{ok:true}),bundlePage:a=>(M.mark=a.mark,{ok:true,jpeg:pic(a.mark||'sans',600,848)}),bundle:a=>(M.bundle=a,{ok:true,id:'e'.repeat(32),size:9,pages:2}),share:a=>(M.shared=a,{ok:true}),reminders:a=>(M.rem=a.list,{ok:true}),page:a=>({ok:true,jpeg:pic('Page '+(a.n+1))})};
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
await p.evaluate(()=>M.text='ACME SARL\nBULLETIN DE PAIE\nPériode du 01/01/2027 au 31/01/2027\nNet à payer 2 000,00');await tap('add');await shot('05b-ajouter');await tap('f');await wait(120);ok(await p.$eval('#per',e=>e.value)==='2027-01','mois de paye lu');ok(await p.$eval('[data-a="ty:pay"]',e=>e.getAttribute('aria-pressed'))==='true','type « fiche de paye » deviné');
await tap('np');await p.type('#pv','<img src=x onerror=alert(1)>Sarah');await tap('y');await wait(60);ok(!(await p.$('#app img')),'texte piégé affiché sans être exécuté');await shot('06-ranger');
await tap('go');await p.evaluate(()=>M.text='');await wait(120);await has('Supprimer l’original','suppression de l’original proposée');await shot('07-original');await tap('y');ok(await p.evaluate(()=>M.log.includes('deleteOriginal')&&M.log.lastIndexOf('saveIndex')<M.log.lastIndexOf('deleteOriginal')),'original supprimé seulement après enregistrement');
await tap('set');await tap('people');await tap('it:0');await tap('r');await p.evaluate(()=>$('pv').value='Sarah');await tap('y');await wait(50);await p.evaluate(()=>onBack());await p.evaluate(()=>onBack());
const add=async(f,type)=>{await p.evaluate(f=>{M.files=f},f);await tap('add');await tap('f');await wait(160);if(type)await tap('ty:'+type);if(await p.$('[data-a="go"]'))await tap('go');await wait(120);await p.evaluate(()=>closeSheet())};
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

// Lecture des dates
const A=(t,k)=>p.evaluate((t,k)=>{const a=analyse(t,k);return[a.type,a.expiry,a.sure,a.period,a.given||null].join()},t,k);
const eq=async(t,w,m,k)=>{const g=await A(t,k);ok(g===w,m+(g===w?'':' : '+g))};
await eq('REPUBLIQUE FRANCAISE\nPASSEPORT\nDate de naissance\n12 08 1990\nDate de délivrance\n16 04 2022\nP<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36UTO7408122F1204159ZE184226B<<<<<10','id,2012-04-15,true,,ANNA','passeport : lignes codées');
await eq('PASSEPORT\nDate de naissance / Date of birth\n12 08 1990\nDate de délivrance / Date of issue\n16 04 2022\nDate d’expiration / Date of expiry\n15 04 2032\nL898902C36UTO7408122F1204150ZE184226B<<<<<10','id,2032-04-15,true,,','passeport : code mal lu ignoré, date imprimée utilisée');
await eq('CARTE NATIONALE D’IDENTITÉ / IDENTITY CARD\nDATE D’EXPIR. / EXPIRY DATE\n11 02 2030\nI<UTOD231458907<<<<<<<<<<<<<<<\n7408122F1204159UTO<<<<<<<<<<<6\nERIKSSON<<ANNA<MARIA<<<<<<<<<<','id,2012-04-15,true,,ANNA','carte d’identité : lignes codées');
await eq('PERMIS DE CONDUIRE\n1. MARTIN\n3. 14.07.81 PARIS\n4a. 01.02.2020 4c. Préfet\n4b. 01.02.2035\n9. B','licence,2035-02-01,true,,','permis : champ 4b');
await eq('ATTESTATION D’ASSURANCE HABITATION\nValable du 01/01/2027 au 31/12/2027\nFait le 15/12/2026','insurance,2027-12-31,true,,','assurance : fin de période');
await eq('CONTRÔLE TECHNIQUE\nDate du contrôle : 03/11/2026\nProchain contrôle avant le 02/11/2028','car,2028-11-02,true,,','contrôle technique');
await eq('FACTURE N° 12\nDate d’échéance : 15/02/2027\nIBAN FR76','bill,,false,,','facture : échéance ignorée');
await eq('Titre de séjour\nValable jusqu’au 3 août 2029','id,2029-08-03,true,,','mois en toutes lettres');
await eq('Bulletin de salaire\nDécembre 2026\nEntrée le 01/03/2019','pay,,false,2026-12,','fiche de paye : mois en lettres');
await eq('Bonjour, rendez-vous le 31/02/2027',',,false,,','date impossible refusée');
// Scan et rappels
await p.evaluate(()=>{home();const d=new Date();d.setDate(d.getDate()+30);M.text='CARTE NATIONALE D’IDENTITÉ\nDate d’expiration\n'+[String(d.getDate()).padStart(2,0),String(d.getMonth()+1).padStart(2,0),d.getFullYear()].join('/')});
await tap('add');await tap('s');await wait(150);await shot('18-scan');await tap('net');await wait(80);ok(await p.evaluate(()=>M.clean),'page blanchie');
await tap('crop');await wait(200);await shot('19-recadrer');const im=await p.$eval('#im',e=>{const r=e.getBoundingClientRect();return[r.left,r.top,r.width,r.height]});
await p.mouse.move(im[0]+im[2]*.1,im[1]+im[3]*.1);await p.mouse.down();await p.mouse.move(im[0]+im[2]*.2,im[1]+im[3]*.25,{steps:5});await p.mouse.up();await tap('ok');await wait(100);ok(await p.evaluate(()=>Math.abs(M.corners[0]-.2)<.01&&Math.abs(M.corners[1]-.25)<.01),'coin déplacé au doigt');
await tap('page');await wait(120);await has('Page 2 sur 2','deuxième page');await tap('ok');await wait(150);ok(/Pièce d’identité/.test(await p.$eval('#nm',e=>e.value))&&!!(await p.$eval('#exp',e=>e.value)),'scan : nom et expiration proposés');await shot('20-date');
await tap('go');await wait(120);await has('moins de 3 mois','document proche de l’expiration signalé tout de suite');await shot('21-bientot');await tap('n');await has('Recevoir les rappels','autorisation expliquée');await tap('y');ok(await p.evaluate(()=>M.log.includes('askNotify')&&M.rem.length===1&&Object.keys(M.rem[0]).join()==='id,d'),'rappel : seulement un numéro et une date');
await wait(3700);await shot('22-accueil');await tap('soon');await shot('23-renouveler');
await p.evaluate(()=>{M.texts={};const x=(id,name,type,o)=>D.docs.push({id:id.repeat(32),name,type,mime:'application/pdf',size:9,pages:1,added:'2027-01-01T10:00:00Z',...o});x('a','Paye nov','pay',{read:true,period:'2026-11'});x('b','Paye déc','pay',{read:true,period:'2026-12'});x('c','Paye jan','pay',{read:true,period:'2027-01'});x('d','Passeport ancien','id',{});M.texts['d'.repeat(32)]='PASSEPORT\nDate d’expiration 01/01/2031';M.index=JSON.stringify(D);return enter()});await wait(300);
await has('à vérifier','ancien document analysé, date à confirmer');ok(!(await p.evaluate(()=>M.rem.some(x=>x.d==='2031-01-01'))),'pas de rappel avant confirmation');await tap('check');await p.click('[data-a^=doc]');await wait(50);await tap('go');await wait(100);ok(await p.evaluate(()=>M.rem.some(x=>x.d==='2031-01-01')),'rappel activé après confirmation');
await tap('type:pay');await wait(100);const y=await txt();ok(y.indexOf('2027 ·')<y.indexOf('2026 ·')&&y.indexOf('décembre 2026')<y.indexOf('novembre 2026'),'fiches de paye par année');await shot('24-payes');
await p.evaluate(()=>{home();M.text='';M.files=[{name:'facture edf.pdf'},{name:'IMG_2031.jpg'}]});await tap('add');await tap('f');await wait(200);await shot('25-plusieurs');await p.evaluate(()=>onBack());await wait(50);ok(await p.evaluate(()=>M.log.slice(-3).includes('delete')),'ajout abandonné : fichiers effacés');
// Glisser d'un document à l'autre
await p.evaluate(()=>{D.docs=D.docs.filter(d=>d.type!=='pay');const x=(id,name,type,mime)=>D.docs.push({id:id.repeat(32),name,type,mime,size:9,pages:1,read:true,added:'2027-01-01T10:00:00Z',period:type==='pay'?'2026-0'+name.slice(-1):null});x('a','Paye 1','pay','application/pdf');x('b','Paye 2','pay','application/pdf');x('c','Paye 3','pay','application/pdf');openType('pay')});await wait(80);
await p.click('[data-a^=doc]');await wait(200);const ttl=()=>p.$eval('.bar b',e=>e.textContent),swipe=async(x1,x2,y2=420)=>{const t=await p.touchscreen.touchStart(x1,400);for(let i=1;i<=6;i++)await t.move(x1+(x2-x1)*i/6,400+(y2-400)*i/6);await t.end();await wait(350)};
ok(await ttl()==='Paye 3'&&(await txt()).includes('1 / 3'),'position dans la liste affichée');
await swipe(330,60);ok(await ttl()==='Paye 2','glisser à gauche : document suivant');await shot('26-glisser');await swipe(330,60);await swipe(330,60);ok(await ttl()==='Paye 1','dernier document : on y reste');
await swipe(60,330);ok(await ttl()==='Paye 2','glisser à droite : document précédent');{const t=await p.touchscreen.touchStart(330,400);await t.move(300,400);await p.evaluate(()=>{const P=$('pages'),u=new Touch({identifier:0,target:P,clientX:60,clientY:405});P.dispatchEvent(new TouchEvent('touchend',{changedTouches:[u],touches:[]}))});await t.end();await wait(300)}ok(await ttl()==='Paye 1','geste rapide sur un téléphone lent');await swipe(60,330);await swipe(200,230,150);ok(await ttl()==='Paye 2','défilement vertical : pas de changement');
await p.evaluate(()=>{const b=$('pages').getBoundingClientRect();for(let i=0;i<2;i++)$('pages').dispatchEvent(new MouseEvent('click',{clientX:b.left+150,clientY:b.top+150}))});await swipe(330,60);ok(await ttl()==='Paye 2','page agrandie : le doigt déplace la page');
await p.evaluate(()=>onBack());await wait(50);ok(await ttl()==='Fiches de paye','retour à la liste');
// Dossier et filigrane
await p.evaluate(()=>home());await shot('27-accueil');await tap('pack');const ids=await p.$$eval('[data-a^="t:"]',e=>e.map(x=>x.dataset.a));await tap('t:'+'b'.repeat(32));await tap('t:'+'a'.repeat(32));await shot('28-choix');ok((await txt()).includes('avec 2 documents'),'deux documents choisis');
await tap('go');await p.type('#to','Agence Martin');await wait(500);ok(await p.evaluate(()=>/^Copie pour Agence Martin, \d\d\/\d\d\/\d{4}$/.test(M.mark)),'filigrane avec destinataire et date');await shot('29-dossier');
await tap('up:1');await wait(60);await tap('sh');await wait(80);ok(await p.evaluate(()=>M.bundle.docs[0].id[0]==='a'&&M.bundle.docs.length===2&&/Agence/.test(M.bundle.mark)&&M.shared.name==='Dossier Agence Martin.pdf'),'dossier partagé dans le bon ordre');
await tap('mk');await tap('sh');await wait(60);ok(await p.evaluate(()=>M.bundle.mark===''),'filigrane désactivable');
await p.evaluate(()=>{home();openType('pay')});await wait(50);await p.click('[data-a^=doc]');await wait(150);await tap('share');await shot('30-partager');await tap('m');await wait(80);ok(!!(await p.$('#to'))&&(await p.evaluate(()=>/^Copie du/.test(M.mark))),'filigrane sur un seul document');
ok(!errs.length,'aucune erreur '+errs.join(' | '));
await p.setViewport({width:320,height:560,deviceScaleFactor:2,hasTouch:true});await p.evaluate(()=>home());await tap('lock');await wait(300);await p.waitForSelector('.keys');await shot('17-petit-ecran');ok(await p.evaluate(()=>document.documentElement.scrollWidth<=320),'petit écran sans débordement');
await b.close();process.exit(n?1:0);
