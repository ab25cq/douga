#!/usr/bin/env python3
"""Build unsigned APK/AAB with SDK tools when Gradle's daemon cannot run.

Uses cached AGP manifest-merger and bundletool, and resolves the app's Maven
runtime dependency closure. No signing keys or passwords are read.
"""
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / 'build' / 'unsigned-sdk'
WORK.mkdir(parents=True, exist_ok=True)
SDK = Path(os.environ.get('ANDROID_HOME', str(Path.home() / 'Library/Android/sdk')))
JAVA_HOME = Path(os.environ.get('JAVA_HOME', '/opt/homebrew/opt/openjdk@17'))
JAVA, JAVAC = JAVA_HOME / 'bin/java', JAVA_HOME / 'bin/javac'
CACHE = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'
MAVEN = WORK / 'maven'
NS = {'m': 'http://maven.apache.org/POM/4.0.0'}
ANDROID_NS = 'http://schemas.android.com/apk/res/android'
ET.register_namespace('android', ANDROID_NS)

def run(args):
    subprocess.run([str(a) for a in args], check=True)

def version_key(value):
    return tuple(int(n) if n.isdigit() else n for n in re.findall(r'\d+|[a-zA-Z]+', value))

missing_downloads = []
class MissingDownload(Exception):
    pass

def stop_for_downloads():
    (WORK / 'missing-downloads.json').write_text(json.dumps(missing_downloads, indent=2))
    print('Missing Maven files:', len(missing_downloads), flush=True)
    sys.exit(2)

def fetch(group, artifact, version, extension):
    name = f'{artifact}-{version}.{extension}'
    cached = list((CACHE / group / artifact / version).rglob(name))
    if cached:
        return cached[0]
    relative = f'{group.replace(".", "/")}/{artifact}/{version}/{name}'
    target = MAVEN / relative
    if not target.exists():
        target.parent.mkdir(parents=True, exist_ok=True)
        repository = 'https://dl.google.com/dl/android/maven2/' if group.startswith(('androidx.', 'com.android.', 'com.google.android.', 'com.google.firebase')) else 'https://repo.maven.apache.org/maven2/'
        if os.environ.get('DOUGA_OFFLINE') == '1':
            missing_downloads.append({'url': repository + relative, 'path': str(target)})
            raise MissingDownload()
        print('Downloading', group, artifact, version, extension, flush=True)
        run(['curl', '-fsSL', '--max-time', '30', '--retry', '2', repository + relative, '-o', target.with_suffix(target.suffix + '.download')])
        target.with_suffix(target.suffix + '.download').replace(target)
    return target

poms = {}
def pom(group, artifact, version):
    key = (group, artifact, version)
    if key in poms:
        return poms[key]
    tree = ET.parse(fetch(*key, 'pom'))
    dependencies = []
    for dependency in tree.findall('./m:dependencies/m:dependency', NS):
        def field(name, default=None):
            return dependency.findtext('m:' + name, default=default, namespaces=NS)
        if field('scope', 'compile') not in ('compile', 'runtime') or field('optional') == 'true':
            continue
        values = [field(n) for n in ('groupId', 'artifactId', 'version')]
        if not all(values) or any('${' in x for x in values):
            raise RuntimeError('Unsupported unresolved Maven dependency: ' + repr(values))
        # These Android POMs use exact-version constraints such as [2.6.2].
        values[2] = values[2].strip('[]')
        if ',' in values[2]:
            raise RuntimeError('Unsupported Maven version range: ' + values[2])
        dependencies.append(tuple(values))
    packaging = tree.findtext('m:packaging', default='jar', namespaces=NS)
    poms[key] = (packaging, dependencies)
    return poms[key]

build_gradle = (ROOT / 'app/build.gradle').read_text()
root_deps = re.findall(r"implementation\s+['\"]([^:'\"]+):([^:'\"]+):([^'\"]+)['\"]", build_gradle)
selected = {}
queue = list(root_deps)
while queue:
    group, artifact, version = queue.pop(0)
    key = (group, artifact)
    if key in selected and version_key(selected[key]) >= version_key(version):
        continue
    selected[key] = version
    # Kotlin 1.8 merged the JDK extension classes into stdlib. Gradle's Kotlin
    # module constraints align these compatibility artifacts to the same version.
    if group == 'org.jetbrains.kotlin' and artifact == 'kotlin-stdlib' and version_key(version) >= version_key('1.8.0'):
        queue.extend((group, name, version) for name in ('kotlin-stdlib-jdk7', 'kotlin-stdlib-jdk8'))
    try:
        queue.extend(pom(group, artifact, version)[1])
    except MissingDownload:
        continue
if missing_downloads:
    stop_for_downloads()

# Only package dependencies reachable from the final selected versions.
ordered = []
visited = set()
def visit(group, artifact):
    if (group, artifact) in visited:
        return
    visited.add((group, artifact))
    version = selected[(group, artifact)]
    for dep_group, dep_artifact, _ in pom(group, artifact, version)[1]:
        visit(dep_group, dep_artifact)
    ordered.append((group, artifact, version))
for group, artifact, _ in root_deps:
    visit(group, artifact)
(WORK / 'dependencies.json').write_text(json.dumps(ordered, indent=2) + '\n')
for coordinate in ordered:
    packaging, _ = pom(*coordinate)
    if packaging != 'pom':
        try:
            fetch(*coordinate, packaging)
        except MissingDownload:
            pass
if missing_downloads:
    stop_for_downloads()

BT = max((SDK / 'build-tools').iterdir(), key=lambda p: version_key(p.name))
compile_sdk = re.search(r'compileSdk\s+(\d+)', build_gradle).group(1)
ANDROID = SDK / f'platforms/android-{compile_sdk}/android.jar'
app_id = re.search(r"applicationId\s+'([^']+)'", build_gradle).group(1)
minimum = re.search(r'minSdk\s+(\d+)', build_gradle).group(1)
target = re.search(r'targetSdk\s+(\d+)', build_gradle).group(1)
version_code = re.search(r'versionCode\s+(\d+)', build_gradle).group(1)
version_name = re.search(r"versionName\s+'([^']+)'", build_gradle).group(1)

for name in ['libraries', 'gen', 'classes', 'dex', 'assets']:
    folder = WORK / name
    if folder.exists():
        shutil.rmtree(folder)
    folder.mkdir()

libraries = []
classpath = []
resource_zips = []
packages = []
for index, coordinate in enumerate(ordered):
    packaging, _ = pom(*coordinate)
    if packaging == 'pom':
        continue
    artifact = fetch(*coordinate, packaging)
    if packaging == 'jar':
        classpath.append(artifact)
        continue
    if packaging != 'aar':
        raise RuntimeError('Unsupported packaging ' + packaging)
    folder = WORK / 'libraries' / ('%03d-' % index + coordinate[1])
    with zipfile.ZipFile(artifact) as archive:
        archive.extractall(folder)
    libraries.append(folder)
    if (folder / 'classes.jar').exists():
        classpath.append(folder / 'classes.jar')
    classpath.extend((folder / 'libs').glob('*.jar'))
    manifest = ET.parse(folder / 'AndroidManifest.xml')
    package = manifest.getroot().get('package')
    if package:
        packages.append(package)
    if (folder / 'res').exists() and any((folder / 'res').rglob('*.*')):
        compiled = folder / 'resources.zip'
        run([BT / 'aapt2', 'compile', '--dir', folder / 'res', '-o', compiled])
        resource_zips.append(compiled)
    if (folder / 'assets').exists():
        shutil.copytree(folder / 'assets', WORK / 'assets', dirs_exist_ok=True)

source_manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
manifest_root = source_manifest.getroot()
manifest_root.set('package', app_id)
manifest_root.set('{' + ANDROID_NS + '}versionCode', version_code)
manifest_root.set('{' + ANDROID_NS + '}versionName', version_name)
uses_sdk = ET.Element('uses-sdk', {'{' + ANDROID_NS + '}minSdkVersion': minimum, '{' + ANDROID_NS + '}targetSdkVersion': target})
manifest_root.insert(0, uses_sdk)
source_manifest.write(WORK / 'app-manifest.xml', encoding='utf-8', xml_declaration=True)

# Use the official AGP manifest merger, including providers/services from AARs.
def tool_classpath(group, artifact):
    candidates = list((CACHE / group / artifact).glob('*'))
    chosen = max(candidates, key=lambda p: version_key(p.name))
    primary = next(chosen.rglob('*.jar'))
    others = []
    for g in CACHE.iterdir():
        if not g.is_dir():
            continue
        for a in g.iterdir():
            versions = [v for v in a.iterdir() if v.is_dir()]
            if not versions:
                continue
            latest = max(versions, key=lambda p: version_key(p.name))
            others.extend(latest.rglob('*.jar'))
    return ':'.join(map(str, [primary] + [p for p in others if p != primary]))

merger_cp = tool_classpath('com.android.tools.build', 'manifest-merger')
run([JAVA, '-cp', merger_cp, 'com.android.manifmerger.Merger', '--main', WORK / 'app-manifest.xml',
     '--libs', ':'.join(str(p / 'AndroidManifest.xml') for p in reversed(libraries)),
     '--placeholder', 'applicationId=' + app_id, '--remove-tools-declarations', '--out', WORK / 'AndroidManifest.xml'])
if not (WORK / 'AndroidManifest.xml').exists():
    raise RuntimeError('Manifest merger did not produce output')

app_resources = WORK / 'app-resources.zip'
run([BT / 'aapt2', 'compile', '--dir', ROOT / 'app/src/main/res', '-o', app_resources])
resource_zips.append(app_resources)
link_args = [BT / 'aapt2', 'link', '-I', ANDROID, '--manifest', WORK / 'AndroidManifest.xml',
             '--auto-add-overlay', '--java', WORK / 'gen', '--extra-packages', ':'.join(sorted(set(packages))),
             '-A', WORK / 'assets']
for archive in resource_zips:
    link_args.extend(['-R', archive])
run([*link_args, '-o', WORK / 'resources.apk'])
sources = list((ROOT / 'app/src/main/java').rglob('*.java')) + list((WORK / 'gen').rglob('*.java'))
run([JAVAC, '-encoding', 'UTF-8', '-source', '17', '-target', '17',
     '-classpath', ':'.join(map(str, [ANDROID, BT / 'core-lambda-stubs.jar'] + classpath)), '-d', WORK / 'classes', *sources])
with zipfile.ZipFile(WORK / 'app-classes.jar', 'w') as archive:
    for file in (WORK / 'classes').rglob('*.class'):
        archive.write(file, file.relative_to(WORK / 'classes'))
run([BT / 'd8', '--release', '--min-api', minimum, '--lib', ANDROID, '--output', WORK / 'dex', WORK / 'app-classes.jar', *classpath])

# Package all library resources that are ordinary JVM resources (e.g. service loaders).
jar_resources = {}
for jar in classpath:
    with zipfile.ZipFile(jar) as archive:
        for name in archive.namelist():
            if name.endswith(('/', '.class')) or name == 'module-info.class':
                continue
            upper = name.upper()
            if upper == 'META-INF/MANIFEST.MF' or upper.endswith(('.SF', '.RSA', '.DSA', '.EC')):
                continue
            data = archive.read(name)
            if name.startswith('META-INF/services/') and name in jar_resources:
                jar_resources[name] += b'\n' + data
            elif name not in jar_resources:
                jar_resources[name] = data

shutil.copy2(WORK / 'resources.apk', WORK / 'unsigned-unaligned.apk')
with zipfile.ZipFile(WORK / 'unsigned-unaligned.apk', 'a', compression=zipfile.ZIP_DEFLATED) as archive:
    for dex in (WORK / 'dex').glob('*.dex'):
        archive.write(dex, dex.name)
    for name, data in jar_resources.items():
        archive.writestr(name, data)
    for library in libraries:
        for native in (library / 'jni').rglob('*.so'):
            archive.write(native, 'lib/' + str(native.relative_to(library / 'jni')))
run([BT / 'zipalign', '-f', '-P', '16', '4', WORK / 'unsigned-unaligned.apk', WORK / 'kantan-douga-unsigned.apk'])
run([BT / 'zipalign', '-c', '-P', '16', '4', WORK / 'kantan-douga-unsigned.apk'])

proto_args = [x for x in link_args]
# --java output was already generated; retaining it creates matching IDs in both formats.
run([*proto_args, '--proto-format', '-o', WORK / 'resources-proto.zip'])
with zipfile.ZipFile(WORK / 'base.zip', 'w', compression=zipfile.ZIP_DEFLATED) as base:
    with zipfile.ZipFile(WORK / 'resources-proto.zip') as archive:
        for name in archive.namelist():
            base.writestr('manifest/AndroidManifest.xml' if name == 'AndroidManifest.xml' else name, archive.read(name))
    for dex in (WORK / 'dex').glob('*.dex'):
        base.write(dex, 'dex/' + dex.name)
    for name, data in jar_resources.items():
        base.writestr('root/' + name, data)
    for library in libraries:
        for native in (library / 'jni').rglob('*.so'):
            base.write(native, 'lib/' + str(native.relative_to(library / 'jni')))
bundle_cp = tool_classpath('com.android.tools.build', 'bundletool')
if (WORK / 'kantan-douga-unsigned.aab').exists():
    (WORK / 'kantan-douga-unsigned.aab').unlink()
run([JAVA, '-cp', bundle_cp, 'com.android.tools.build.bundletool.BundleToolMain', 'build-bundle', '--modules=' + str(WORK / 'base.zip'), '--output=' + str(WORK / 'kantan-douga-unsigned.aab')])
run([JAVA, '-cp', bundle_cp, 'com.android.tools.build.bundletool.BundleToolMain', 'validate', '--bundle=' + str(WORK / 'kantan-douga-unsigned.aab')])
run([BT / 'aapt', 'dump', 'badging', WORK / 'kantan-douga-unsigned.apk'])
for name in ['kantan-douga-unsigned.apk', 'kantan-douga-unsigned.aab']:
    shutil.copy2(WORK / name, ROOT / name)
print('Created unsigned kantan-douga-unsigned.apk and kantan-douga-unsigned.aab, version', version_name, '/', version_code, flush=True)
