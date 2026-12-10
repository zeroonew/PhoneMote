# -*- coding: utf-8 -*-
"""PhoneMote 蓝牙 HID 版独立构建脚本，不依赖 Gradle。"""
import glob
import os
import shutil
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
PROJ = os.path.dirname(os.path.dirname(ROOT))
SDK = None
BUILD = os.path.join(PROJ, '.temp', 'build', 'bluetooth-hid')
OUT_APK = os.path.join(PROJ, 'dist', 'PhoneMote.apk')
KEYSTORE = os.path.join(ROOT, 'debug.keystore')
VERSION_FILE = os.path.join(ROOT, 'version.properties')
IS_WINDOWS = os.name == 'nt'


def discover_sdk():
    candidates = [
        os.environ.get('PHONEMOTE_ANDROID_SDK'),
        os.environ.get('ANDROID_SDK_ROOT'),
        os.environ.get('ANDROID_HOME'),
        os.path.join(PROJ, '.temp', 'android-sdk'),
    ]
    for candidate in candidates:
        if candidate and os.path.isdir(candidate):
            return os.path.abspath(candidate)
    sys.exit('未找到 Android SDK。请设置 ANDROID_SDK_ROOT，或安装到项目 .temp/android-sdk。')


def find_build_tool(sdk, name):
    suffixes = {'aapt2': '.exe', 'd8': '.bat', 'zipalign': '.exe', 'apksigner': '.bat'}
    filename = name + suffixes[name] if IS_WINDOWS else name
    for folder in ('build-tools', 'build-tools-extract'):
        hits = glob.glob(os.path.join(sdk, folder, '**', filename), recursive=True)
        if hits:
            return sorted(hits, reverse=True)[0]
    sys.exit('未找到 Android Build-Tools 工具 %s（SDK：%s）' % (filename, sdk))


def find_android_jar(sdk):
    preferred = [
        os.path.join(sdk, 'platforms', 'android-35', 'android.jar'),
        os.path.join(sdk, 'platform-extract', 'android-35', 'android.jar'),
    ]
    for path in preferred:
        if os.path.isfile(path):
            return path
    for folder in ('platforms', 'platform-extract'):
        hits = glob.glob(os.path.join(sdk, folder, '**', 'android.jar'), recursive=True)
        if hits:
            return sorted(hits, reverse=True)[0]
    sys.exit('未找到 android.jar。请安装 Android Platform 35。')


def run(cmd):
    cmd = [str(c) for c in cmd]
    if IS_WINDOWS and cmd[0].lower().endswith(('.bat', '.cmd')):
        cmd = ['cmd', '/c'] + cmd
    print('>>', ' '.join(cmd)[:240])
    subprocess.run(cmd, check=True)


def load_version():
    values = {}
    with open(VERSION_FILE, 'r', encoding='utf-8') as f:
        for raw in f:
            line = raw.strip()
            if not line or line.startswith('#') or '=' not in line:
                continue
            key, value = line.split('=', 1)
            values[key.strip()] = value.strip()
    code = values.get('VERSION_CODE', '')
    name = values.get('VERSION_NAME', '')
    if not code.isdigit() or int(code) < 1 or not name:
        sys.exit('version.properties 必须包含正整数 VERSION_CODE 和非空 VERSION_NAME。')
    return code, name


def mount_ascii_directory(path):
    """兼容不能读取中文参数路径的 aapt2；构建结束后解除临时盘符。"""
    if not IS_WINDOWS or path.isascii():
        return None
    for letter in 'ZYXWVUTSRQPONMLKJ':
        drive = letter + ':'
        if os.path.exists(drive + '\\'):
            continue
        subprocess.run(['subst', drive, path], check=True)
        return drive
    raise RuntimeError('没有可用的临时盘符，请释放一个盘符后重试。')


def rebase_under_project(path, source_proj, drive):
    if path is None:
        return None
    try:
        rel = os.path.relpath(path, source_proj)
    except ValueError:
        return path
    if rel == os.pardir or rel.startswith(os.pardir + os.sep):
        return path
    return os.path.join(drive + '\\', rel)


def signing_config():
    custom = os.environ.get('PHONEMOTE_KEYSTORE')
    if custom:
        required = ['PHONEMOTE_STORE_PASS', 'PHONEMOTE_KEY_ALIAS', 'PHONEMOTE_KEY_PASS']
        missing = [name for name in required if not os.environ.get(name)]
        if missing:
            sys.exit('自定义签名还缺少环境变量：' + ', '.join(missing))
        keystore = os.path.abspath(custom)
        if not os.path.isfile(keystore):
            sys.exit('签名文件不存在：' + keystore)
        return (keystore, os.environ['PHONEMOTE_KEY_ALIAS'],
                'env:PHONEMOTE_STORE_PASS', 'env:PHONEMOTE_KEY_PASS')

    if not os.path.exists(KEYSTORE):
        print('未提供正式签名，将生成本地调试密钥；它不能覆盖安装其他签名构建。')
        run(['keytool', '-genkeypair', '-keystore', KEYSTORE,
             '-storepass', 'android', '-alias', 'androiddebugkey', '-keypass', 'android',
             '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
             '-dname', 'CN=PhoneMote Debug'])
    return KEYSTORE, 'androiddebugkey', 'pass:android', 'pass:android'


def build_android():
    for tool in ('javac', 'jar', 'keytool'):
        if not shutil.which(tool):
            sys.exit('未找到 %s。请安装 JDK 17，并把其 bin 目录加入 PATH。' % tool)

    version_code, version_name = load_version()
    aapt2 = find_build_tool(SDK, 'aapt2')
    d8 = find_build_tool(SDK, 'd8')
    zipalign = find_build_tool(SDK, 'zipalign')
    apksigner = find_build_tool(SDK, 'apksigner')
    android_jar = find_android_jar(SDK)

    shutil.rmtree(BUILD, ignore_errors=True)
    for sub in ('gen', 'classes', 'dex'):
        os.makedirs(os.path.join(BUILD, sub), exist_ok=True)
    unsigned = os.path.join(BUILD, 'unsigned.apk')
    compiled_res = os.path.join(BUILD, 'compiled-res.zip')

    run([aapt2, 'compile', '--dir', os.path.join(ROOT, 'res'), '-o', compiled_res])
    run([aapt2, 'link', '-I', android_jar,
         '--manifest', os.path.join(ROOT, 'AndroidManifest.xml'),
         '--java', os.path.join(BUILD, 'gen'),
         '-A', os.path.join(ROOT, 'assets'),
         '--auto-add-overlay',
         '-R', compiled_res,
         '--min-sdk-version', '28', '--target-sdk-version', '35',
         '--version-code', version_code, '--version-name', version_name,
         '-o', unsigned])

    sources = glob.glob(os.path.join(ROOT, 'src', '**', '*.java'), recursive=True)
    sources += glob.glob(os.path.join(BUILD, 'gen', '**', '*.java'), recursive=True)
    run(['javac', '-encoding', 'UTF-8', '-source', '1.8', '-target', '1.8',
         '-cp', android_jar, '-d', os.path.join(BUILD, 'classes')] + sources)

    classes_jar = os.path.join(BUILD, 'classes.jar')
    run(['jar', 'cf', classes_jar, '-C', os.path.join(BUILD, 'classes'), '.'])
    run([d8, '--release', '--lib', android_jar,
         '--output', os.path.join(BUILD, 'dex'), classes_jar])
    with zipfile.ZipFile(unsigned, 'a', zipfile.ZIP_DEFLATED) as z:
        z.write(os.path.join(BUILD, 'dex', 'classes.dex'), 'classes.dex')

    aligned = os.path.join(BUILD, 'aligned.apk')
    run([zipalign, '-f', '4', unsigned, aligned])
    keystore, alias, store_pass, key_pass = signing_config()
    os.makedirs(os.path.dirname(OUT_APK), exist_ok=True)
    run([apksigner, 'sign', '--ks', keystore, '--ks-key-alias', alias,
         '--ks-pass', store_pass, '--key-pass', key_pass,
         '--out', OUT_APK, aligned])
    run([apksigner, 'verify', '--print-certs', OUT_APK])
    print('版本: %s (%s)' % (version_name, version_code))


def main():
    global ROOT, PROJ, SDK, BUILD, OUT_APK, KEYSTORE, VERSION_FILE
    source_proj = PROJ
    SDK = discover_sdk()
    display_out = OUT_APK
    mounted_drives = []
    try:
        drive = mount_ascii_directory(PROJ)
        if drive:
            mounted_drives.append(drive)
            ROOT = rebase_under_project(ROOT, source_proj, drive)
            SDK = rebase_under_project(SDK, source_proj, drive)
            BUILD = rebase_under_project(BUILD, source_proj, drive)
            OUT_APK = rebase_under_project(OUT_APK, source_proj, drive)
            KEYSTORE = rebase_under_project(KEYSTORE, source_proj, drive)
            VERSION_FILE = rebase_under_project(VERSION_FILE, source_proj, drive)
            PROJ = drive + '\\'
        sdk_drive = mount_ascii_directory(SDK)
        if sdk_drive:
            mounted_drives.append(sdk_drive)
            SDK = sdk_drive + '\\'
        build_android()
        print('\n构建成功: %s (%.1f KB)' % (display_out, os.path.getsize(display_out) / 1024))
    finally:
        for mounted_drive in reversed(mounted_drives):
            subprocess.run(['subst', mounted_drive, '/D'], check=True)


if __name__ == '__main__':
    main()
