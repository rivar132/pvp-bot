@echo off
cd /d "%~dp0"
call gradlew.bat build
echo.
echo If it says BUILD SUCCESSFUL, your mod is in the build\libs folder.
pause
