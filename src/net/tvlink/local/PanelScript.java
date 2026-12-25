package net.tvlink.local;

/** Only the paired laptop receives this script. Kept inline so the TV serves no external files. */
final class PanelScript {
    private PanelScript(){}
    static final String CODE =
        "const el=id=>document.getElementById(id), view=el('view'), form=el('remote');\n" +
        "const buttons=[...form.querySelectorAll('button')],token=form.elements.ticket.value;\n" +
        "let stopped=false, command=false, polling=false, moving=false, misses=0, moved=0;\n" +
        "let current=0, generation=0, imageURL='', periodic=0;\n" +
        "function clearImage(){\n" +
        "  if(imageURL)URL.revokeObjectURL(imageURL);\n" +
        "  imageURL='';current=0;generation=0;\n" +
        "  view.hidden=true;view.removeAttribute('src');\n" +
        "  el('help').textContent='Preview is available only while TV Link is on screen.';\n" +
        "}\n" +
        "function end(msg){\n" +
        "  stopped=true;clearInterval(periodic);clearImage();\n" +
        "  buttons.forEach(k=>k.disabled=true);\n" +
        "  if(el('apps'))el('apps').replaceChildren();\n" +
        "  form.elements.ticket.value='';\n" +
        "  el('state').textContent='Disconnected';el('notice').textContent=msg;\n" +
        "  ['time','clock','events','info'].forEach(id=>el(id).textContent='');\n" +
        "}\n" +
        "function show(r,data){\n" +
        "  const size=Number(r.headers.get('X-Details')),id=Number(r.headers.get('X-Image'));\n" +
        "  if(!size || size>data.byteLength)throw Error('Incomplete update');\n" +
        "  const lines=new TextDecoder().decode(new Uint8Array(data,0,size)).split('\\n');\n" +
        "  const s=Number(lines.shift()),offset=Math.abs(Date.now()-Number(lines.shift()));\n" +
        "  el('time').textContent=Math.floor(s/60)+':'+String(s%60).padStart(2,'0')+' left';\n" +
        "  el('clock').textContent=offset>300000?'The clocks differ by over five minutes. Check date and time.':'';\n" +
        "  const parts=lines.join('\\n').split('\\n\\n');\n" +
        "  el('info').textContent=parts[0];el('events').textContent=parts.slice(1).join('\\n\\n');\n" +
        "  if(!id||document.hidden){clearImage();return;}\n" +
        "  if(data.byteLength>size){\n" +
        "    const next=URL.createObjectURL(new Blob([new Uint8Array(data,size)],{type:'image/jpeg'}));\n" +
        "    if(imageURL)URL.revokeObjectURL(imageURL);\n" +
        "    current=id;generation=Number(r.headers.get('X-View'));imageURL=next;\n" +
        "    view.src=next;view.hidden=false;\n" +
        "    el('help').textContent='Click a button in this preview to control TV Link.';\n" +
        "  }\n" +
        "}\n" +
        "async function request(action){\n" +
        "  const c=new AbortController(), timer=setTimeout(()=>c.abort(),5000);\n" +
        "  try{\n" +
        "    const r=await fetch('/',{method:'POST',signal:c.signal,cache:'no-store',\n" +
        "        headers:{'Content-Type':'application/x-www-form-urlencoded'},\n" +
        "        body:'ticket='+token+'&pick='+action});\n" +
        "    const data=await r.arrayBuffer();\n" +
        "    if(stopped)return;\n" +
        "    if(r.status===409||r.status===429){\n" +
        "      if(!action.startsWith('MOVE'))el('notice').textContent=new TextDecoder().decode(data);\n" +
        "      if(r.status===409)clearImage();\n" +
        "      return;\n" +
        "    }\n" +
        "    if(!r.ok){end('Pair again on the TV.');return;}\n" +
        "    if(action==='END'){end('Session ended.');return;}\n" +
        "    if(action.startsWith('MOVE'))return;\n" +
        "    if(action.startsWith('REFRESH')||action==='QUIET'){\n" +
        "      show(r,data);\n" +
        "      if(misses)el('notice').textContent='Live updates restored.';\n" +
        "      misses=0;\n" +
        "    }else el('notice').textContent=new TextDecoder().decode(data);\n" +
        "  }catch(e){\n" +
        "    if(stopped||action.startsWith('MOVE'))return;\n" +
        "    if(action==='END'){end('No reply. Press Back in TV Link on the TV to confirm it stopped.');return;}\n" +
        "    el('notice').textContent='No reply from TV. Retrying status…';\n" +
        "    if(++misses>=3)end('Connection lost. Check TV Link on the TV.');\n" +
        "  }finally{clearTimeout(timer);}\n" +
        "}\n" +
        "async function poll(){\n" +
        "  if(stopped||polling)return;\n" +
        "  polling=true;\n" +
        "  try{await request(document.hidden?'QUIET':'REFRESH'+current);}\n" +
        "  finally{polling=false;}\n" +
        "}\n" +
        "async function send(action){\n" +
        "  if(stopped||command)return;\n" +
        "  command=true;\n" +
        "  try{await request(action);}\n" +
        "  finally{command=false;}\n" +
        "  if(!stopped)setTimeout(poll,400);\n" +
        "}\n" +
        "function point(e,click){\n" +
        "  if(stopped||view.hidden||!view.complete||!generation||command)return;\n" +
        "  const rect=view.getBoundingClientRect();\n" +
        "  const scale=v=>Math.max(0,Math.min(999,Math.floor(1000*v)));\n" +
        "  const p=scale((e.clientX-rect.left)/rect.width)+','+scale((e.clientY-rect.top)/rect.height)+','+generation;\n" +
        "  if(click){send('CLICK'+p);return;}\n" +
        "  if(moving||Date.now()-moved<200||polling)return;\n" +
        "  moved=Date.now();moving=true;\n" +
        "  request('MOVE'+p).finally(()=>moving=false);\n" +
        "}\n" +
        "view.onerror=()=>{if(view.hasAttribute('src'))clearImage();};\n" +
        "view.onmousemove=e=>point(e,false);view.onclick=e=>point(e,true);view.ondragstart=()=>false;\n" +
        "buttons.forEach(k=>k.onclick=()=>send(k.value==='LAUNCH'?el('apps').value:k.value));\n" +
        "function schedule(){\n" +
        "  if(stopped)return;\n" +
        "  clearInterval(periodic);if(document.hidden)clearImage();\n" +
        "  poll();periodic=setInterval(poll,document.hidden?10000:2000);\n" +
        "}\n" +
        "document.addEventListener('visibilitychange',schedule);\n" +
        "window.addEventListener('pagehide',()=>end('Page closed. Pair again on the TV.'));\n" +
        "schedule();\n";
}
