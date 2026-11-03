@echo off
rem ============================================================
rem PM deploy shortcut for Windows: upload + upgrade + logs.
rem Same wrapper rules as pm.cmd (ASCII-only, keep window open when
rem double-clicked, require PowerShell 7).
rem Usage: deploy.cmd v3.7.5 -AiVersion v1.2.5 -Server lhim@10.254.208.87
rem ============================================================
setlocal
chcp 65001 >nul 2>nul
title PM Deploy

where pwsh >nul 2>nul
if errorlevel 1 goto nopwsh

pwsh -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy.ps1" %*
set "RC=%ERRORLEVEL%"

if "%~1"=="" pause
exit /b %RC%

:nopwsh
echo.
echo [!] PowerShell 7 (pwsh) not found.
echo     Install it first:  winget install --id Microsoft.PowerShell
echo.
pause
exit /b 1
