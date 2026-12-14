@echo off
if exist "%~dp0CrossWave.exe" (
    start "" "%~dp0CrossWave.exe"
    exit /b 0
)
if exist "%~dp0AudioBridge.exe" (
    start "" "%~dp0AudioBridge.exe"
    exit /b 0
)
cd /d "%~dp0windows-receiver"
where pythonw >nul 2>&1
if %ERRORLEVEL% EQU 0 (
    start "" pythonw audio_bridge.py
) else (
    python audio_bridge.py
    if %ERRORLEVEL% NEQ 0 pause
)
