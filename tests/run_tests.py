# -*- coding: utf-8 -*-
"""运行 PhoneMote 的可自动化回归测试；不启动真实 HID 或鼠标输入。"""
import os
import shutil
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TESTS = os.path.join(ROOT, 'tests')


def require(tool):
    if not shutil.which(tool):
        sys.exit('缺少测试依赖：%s。请按 README 配置测试环境。' % tool)


def run(cmd):
    print('\n>> ' + ' '.join(str(c) for c in cmd))
    subprocess.run([str(c) for c in cmd], cwd=ROOT, check=True)


def check_python_syntax():
    for relative in ('pc/server.py', 'pc/cert_gen.py', 'android/bluetooth-hid/build.py'):
        path = os.path.join(ROOT, relative)
        with open(path, 'r', encoding='utf-8') as f:
            compile(f.read(), path, 'exec')
        print('PASS Python syntax: ' + relative)


def main():
    require('node')
    require('javac')
    require('java')
    check_python_syntax()
    run(['node', os.path.join(TESTS, 'bluetooth-ui.test.js')])

    classes = os.path.join(ROOT, '.temp', 'tests', 'java')
    shutil.rmtree(classes, ignore_errors=True)
    os.makedirs(classes, exist_ok=True)
    run(['javac', '-encoding', 'UTF-8', '-d', classes,
         os.path.join(ROOT, 'android', 'bluetooth-hid', 'src', 'com', 'btmouse', 'HidProtocol.java'),
         os.path.join(ROOT, 'android', 'bluetooth-hid', 'src', 'com', 'btmouse', 'VolumeKeyRouter.java'),
         os.path.join(TESTS, 'java', 'com', 'btmouse', 'HidProtocolTest.java'),
         os.path.join(TESTS, 'java', 'com', 'btmouse', 'VolumeKeyRouterTest.java')])
    run(['java', '-cp', classes, 'com.btmouse.HidProtocolTest'])
    run(['java', '-cp', classes, 'com.btmouse.VolumeKeyRouterTest'])

    if os.name == 'nt':
        run([sys.executable, os.path.join(TESTS, 'test_server.py')])
    else:
        print('SKIP network receiver tests: server.py currently supports Windows only.')
    print('\nALL AVAILABLE TESTS PASSED')


if __name__ == '__main__':
    main()
