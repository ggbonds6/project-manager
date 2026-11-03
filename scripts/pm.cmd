@echo off
rem ============================================================
rem PM deploy entry for Windows.
rem Purpose: run pm.ps1 with PowerShell 7 (pwsh) and KEEP the window
rem open when double-clicked (otherwise the console closes instantly).
rem
rem Keep this file ASCII-only: cmd.exe parses batch files in the OEM
rem codepage; non-ASCII bytes here would garble or break on some hosts.
rem All Chinese UI text lives in pm.ps1 (PowerShell handles UTF-8).
rem ============================================================
setlocal
chcp 65001 >nul 2>nul
title PM Deploy

where pwsh >nul 2>nul
if errorlevel 1 goto nopwsh

pwsh -NoProfile -ExecutionPolicy Bypass -File "%~dp0pm.ps1" %*
set "RC=%ERRORLEVEL%"

rem Double-click (no arguments) = interactive menu -> wait for a key.
rem Called with arguments (scripted/CI) -> return immediately.
if "%~1"=="" pause
exit /b %RC%

:nopwsh
echo.
echo [!] PowerShell 7 (pwsh) not found.
echo     Install it first:  winget install --id Microsoft.PowerShell
echo     (This project requires PowerShell 7; Windows PowerShell 5.1 is not enough.)
echo.
pause
exit /b 1
