@echo off
setlocal
cd /d "%~dp0"
if exist build\test-classes rmdir /s /q build\test-classes
mkdir build\test-classes
dir /s /b src\main\java\*.java > build\test-sources.txt
dir /s /b test\*.java >> build\test-sources.txt
javac -encoding UTF-8 -d build\test-classes @build\test-sources.txt
if errorlevel 1 exit /b 1
java -cp build\test-classes SelfTest
if errorlevel 1 exit /b 1
java -cp build\test-classes LoadTest
if errorlevel 1 exit /b 1
java -cp build\test-classes LinkTest
exit /b %errorlevel%
