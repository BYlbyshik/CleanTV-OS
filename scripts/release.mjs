// Release verification runs on the maintainer's machine. No signing secret is needed here.
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { createReadStream, existsSync, readFileSync, writeFileSync } from 'node:fs';
import { basename } from 'node:path';
import { fileURLToPath } from 'node:url';
process.chdir(fileURLToPath(new URL('../',import.meta.url)));
const version=JSON.parse(readFileSync('studio/src-tauri/tauri.conf.json')).version;
if(!/^\d+\.\d+\.\d+$/.test(version)) throw Error('Expected a semantic version');
const tag='v'+version;
const files=[
 'out/CleanTV-Launcher.apk',
 'out/CleanTV-Studio-'+version+'-x64-setup.exe',
 'out/CleanTV-Studio-'+version+'-amd64.deb',
 'out/cleantv-cli-linux-x86_64',
 'out/cleantv-cli-windows-x86_64.exe',
 'out/CleanTV-Licenses.zip',
 '.local/sources/android-tools-static-36.0.1-src-windows.zip',
 '.local/sources/android-tools-static-36.0.1-src.tar.gz'
];
const upstream={
 'android-tools-static-36.0.1-src-windows.zip':'391e4325ffd3f4c494a506f918f78b18cca8a91b34b2d3ada69d3c5200248aca',
 'android-tools-static-36.0.1-src.tar.gz':'6aff0c12aa8d22f3621845fb2dd7e1fb874546761376f9791312c4939cab38e6'
};
async function digest(file){
 const h=createHash('sha256');
 for await(const chunk of createReadStream(file)) h.update(chunk);
 return h.digest('hex');
}
const sums=new Map();
for (const path of files) {
 if(!existsSync(path))throw Error('Missing '+path);
 const name=basename(path),hash=await digest(path);
 if(upstream[name]&&upstream[name]!==hash)throw Error('Unexpected third-party archive '+name);
 sums.set(name,hash);
}
const text=Array.from(sums,([file,hash])=>hash+'  '+file+'\n').join('');
writeFileSync('out/SHA256SUMS',text);
console.log(text);
if(process.argv.includes('--verify-github')){
 sums.set('SHA256SUMS',await digest('out/SHA256SUMS'));
 const assets=JSON.parse(execFileSync(process.env.GH_BIN||'gh',['release','view',tag,'--repo','BYlbyshik/CleanTV-OS','--json','assets'],{encoding:'utf8'})).assets;
 if(assets.length!==sums.size)throw Error('Unexpected release asset count');
 for(const [name,hash] of sums){
  const found=assets.find(a=>a.name===name);
  if(!found || found.state!=='uploaded'||found.digest!=='sha256:'+hash)throw Error('Remote digest mismatch '+name);
 }
 console.log('All '+sums.size+' release assets verified on GitHub');
}
