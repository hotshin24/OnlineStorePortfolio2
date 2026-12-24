import { chromium } from "playwright"; const b=await chromium.launch();
const U=["/","/category","/terms","/privacy","/bag","/login","/track-order","/find-account","/terms","/"];
for (const mode of ["창 하나로 계속","창 하나, 모바일","캐시 끔"]) { const x=await b.newContext({locale:"en-US",timezoneId:"Asia/Seoul",viewport:mode.includes("모바일")?{width:390,height:844}:{width:1280,height:800}}),p=await x.newPage(); if(mode==="캐시 끔"){const c=await x.newCDPSession(p);await c.send("Network.setCacheDisabled",{cacheDisabled:true});}
 const out=[]; let e=[]; p.on("pageerror",m=>e.push((m.message.match(/args\[\]=(\w*)/)||[,m.message.slice(0,200)])[1])); for(const u of U){ e=[]; await p.goto(process.argv[2]+u,{waitUntil:"domcontentloaded"}); await p.waitForTimeout(1500); out.push(`${u}${e.length?" ✗"+e.join(","):""}`);} console.log(mode,out.join("  ")); await x.close(); }
await b.close();
