'use strict';
const keys=['total_ndrs','contacted','resolved','rescue_actions','human_queue','pending_writebacks','median_resolution_minutes'];
const formatter=new Intl.NumberFormat('en-IN',{maximumFractionDigits:1});
const updated=document.getElementById('updated');
const errorBox=document.getElementById('review-error');
const refresh=document.getElementById('refresh-review');
async function load(){
    refresh.disabled=true;
    errorBox.classList.add('hidden');
    try{
        const response=await fetch('/api/reviewer/summary',{cache:'no-store',credentials:'omit'});
        if(response.status===404)throw new Error('Reviewer access is not enabled.');
        if(!response.ok)throw new Error('The live sandbox summary is temporarily unavailable. Try Refresh.');
        const data=await response.json();
        if(data.mode!=='SANDBOX_READ_ONLY'||!data.metrics)throw new Error('Unexpected response.');
        const m=data.metrics;
        for(const key of keys){
            const v=m[key];
            document.getElementById(key).textContent=typeof v==='number'&&Number.isFinite(v)?formatter.format(v)+(key==='median_resolution_minutes'?' min':''):'-';
        }
        document.getElementById('rescue-note').textContent=typeof m.rescue_percentage==='number'?formatter.format(m.rescue_percentage)+'% of contacted; not delivered parcels':'Confirmed recovery requests';
        updated.textContent='Updated '+new Date().toLocaleTimeString('en-IN',{timeZone:'Asia/Kolkata',hour:'2-digit',minute:'2-digit'})+' IST';
    }catch(error){
        for(const key of keys)document.getElementById(key).textContent='-';
        document.getElementById('rescue-note').textContent='Confirmed recovery requests';
        updated.textContent='Not connected';
        errorBox.textContent=error.message||'Unable to load reviewer summary.';
        errorBox.classList.remove('hidden');
    }finally{refresh.disabled=false;}
}
refresh.addEventListener('click',load);
load();