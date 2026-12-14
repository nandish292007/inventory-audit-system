@echo off
rem Launcher for Windows. Usage: run.bat [--seed] | run.bat test | run.bat package
cd /d "%~dp0"

where mvn >nul 2>nul
if errorlevel 1 (
  echo Maven (mvn) was not found. Install Maven 3.8+ and JDK 17+, then run this again.
  exit /b 1
)

if "%1"=="test" (
  call mvn -q test
  exit /b %errorlevel%
)
if "%1"=="package" (
  call mvn -q package -DskipTests
  echo Built target\inventory-audit-system-1.0.0.jar
  echo Run it with: java -jar target\inventory-audit-system-1.0.0.jar --seed
  exit /b %errorlevel%
)

call mvn -q compile exec:java -Dexec.args="%*"
