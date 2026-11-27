@echo off
setlocal
cd /d "%~dp0"
if exist build\classes rmdir /s /q build\classes
mkdir build\classes
dir /s /b src\main\java\*.java > build\sources.txt
javac -encoding UTF-8 -d build\classes @build\sources.txt
if errorlevel 1 exit /b 1
jar --create --file build\goi-va-nhan.jar --main-class vn.chatcall.Main -C build\classes .
if errorlevel 1 exit /b 1
echo Da tao build\goi-va-nhan.jar
