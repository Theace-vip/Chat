@echo off
setlocal
cd /d "%~dp0"
if not exist build\goi-va-nhan.jar call build.bat
if errorlevel 1 exit /b 1
java -jar build\goi-va-nhan.jar
