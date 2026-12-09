@echo off
setlocal
rem PhoneMote 接收器一键启动；请先按 README 安装 Python 依赖。
cd /d "%~dp0pc"
where py >nul 2>nul
if errorlevel 1 (
  start "PhoneMote Receiver" /min python server.py
) else (
  start "PhoneMote Receiver" /min py server.py
)
echo PhoneMote receiver started.
echo 手机浏览器访问 https://^<电脑局域网IPv4^>:8768/
echo 接收器没有访问认证，请仅在可信局域网运行，不要暴露到公网。
timeout /t 5 >nul
