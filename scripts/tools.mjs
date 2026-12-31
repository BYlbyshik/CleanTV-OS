// Pin android-tools-static. Its components and license terms are in resources/licenses/ADB.txt.
import { mkdirSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
process.chdir(fileURLToPath(new URL('../',import.meta.url)));
const os=process.argv[2] ?? (process.platform==='win32'?'windows':process.platform);
const digests={
 windows:'2adaf21469000fc86bb1f955d92505b238e7a5a0f3a29f9e37a7b68507e02056',
 linux:'a49e62b843b4520ad0e10cff3ef0e211b23ecaa27fdcff56f2faafef1e04c317'
};
if(!Object.hasOwn(digests,os)||process.arch!=='x64')throw Error('Target requires Windows/Linux x86_64');
const name='android-tools-static-'+os+'-standardlayout-x86_64.tar.gz';
const archive='.local/'+name, dir='tools/bin/'+os;
mkdirSync(dir,{recursive:true});mkdirSync('.local',{recursive:true});
if(!existsSync(archive)){
 const res=await fetch('https://github.com/meator/android-tools-static/releases/download/36.0.1/'+name);
 if(!res.ok)throw Error(res.statusText);
 writeFileSync(archive,Buffer.from(await res.arrayBuffer()));
}
if(createHash('sha256').update(readFileSync(archive)).digest('hex')!==digests[os])throw Error('android-tools SHA-256 mismatch');
const entries=['adb','fastboot'];
if (os==='windows')entries.push('AdbWinApi.dll','AdbWinUsbApi.dll');
execFileSync('tar',['-xzf',archive,'-C',dir,'--strip-components=1',...entries.map(x=>'android-tools-static/'+x)]);
if(os==='windows')for (const name of ['adb','fastboot'])renameSync(dir+'/'+name,dir+'/'+name+'.exe');
console.log('Verified android-tools-static 36.0.1 for '+os);
