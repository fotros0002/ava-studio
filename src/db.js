const DB='ava-studio',VERSION=1;let opening;
export function openDB(){return opening||(opening=new Promise((ok,no)=>{const r=indexedDB.open(DB,VERSION);r.onupgradeneeded=()=>{const d=r.result;if(!d.objectStoreNames.contains('recordings'))d.createObjectStore('recordings',{keyPath:'id'});if(!d.objectStoreNames.contains('settings'))d.createObjectStore('settings',{keyPath:'key'});};r.onsuccess=()=>ok(r.result);r.onerror=()=>no(r.error)}))}
function run(store,mode,fn){return openDB().then(db=>new Promise((ok,no)=>{const t=db.transaction(store,mode),r=fn(t.objectStore(store));r.onsuccess=()=>ok(r.result);r.onerror=()=>no(r.error)}))}
export const all=()=>run('recordings','readonly',s=>s.getAll()).then(a=>a.sort((x,y)=>y.createdAt-x.createdAt));
export const get=id=>run('recordings','readonly',s=>s.get(id));
export const put=x=>run('recordings','readwrite',s=>s.put(x));
export const remove=id=>run('recordings','readwrite',s=>s.delete(id));
export const setting=(key,value)=>value===undefined?run('settings','readonly',s=>s.get(key)).then(x=>x?.value):run('settings','readwrite',s=>s.put({key,value}));
export async function estimate(){return navigator.storage?.estimate?.()||null}
