#!/usr/bin/env python3
"""Run the cached Android Lint CLI without a Gradle daemon."""
from pathlib import Path
import os, re, shutil, subprocess

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / 'build/lint-project'
WORK.mkdir(parents=True, exist_ok=True)
shutil.copy2(ROOT / 'build/unsigned-sdk/AndroidManifest.xml', WORK / 'AndroidManifest.xml')
(WORK / 'project.properties').write_text('target=android-36\n')
CACHE = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'
def version(p):
    return tuple(int(v) if v.isdigit() else v for v in re.findall(r'\d+|[a-zA-Z]+', p.name))
cp=[]
for group in CACHE.iterdir():
    for artifact in group.iterdir():
        if not artifact.is_dir(): continue
        versions=[v for v in artifact.iterdir() if v.is_dir()]
        if versions: cp.extend(map(str, max(versions,key=version).rglob('*.jar')))
env=dict(os.environ)
env['ANDROID_USER_HOME']=str(ROOT / '.android-user')
env.pop('ANDROID_SDK_HOME',None)
Path(env['ANDROID_USER_HOME']).mkdir(exist_ok=True)
java=Path(env.get('JAVA_HOME','/opt/homebrew/opt/openjdk@17')) / 'bin/java'
libs=':'.join(map(str,(ROOT / 'build/unsigned-sdk/libraries').glob('*/classes.jar')))
result=subprocess.run([str(java),'-Xmx2g','-cp',':'.join(cp),'com.android.tools.lint.Main',
    '--offline','--exitcode','--sdk-home',str(Path(env.get('ANDROID_HOME',str(Path.home() / 'Library/Android/sdk')))),
    '--compile-sdk-version','36','--java-language-level','17',
    '--sources',str(ROOT / 'app/src/main/java'),'--resources',str(ROOT / 'app/src/main/res'),
    '--classpath',str(ROOT / 'build/unsigned-sdk/classes'),'--libraries',libs,
    '--xml',str(ROOT / 'build/lint-results.xml'),'--text',str(ROOT / 'build/lint-results.txt'),str(WORK)],env=env)
raise SystemExit(result.returncode)
