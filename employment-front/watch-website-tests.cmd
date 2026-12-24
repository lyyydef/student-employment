@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
python "%~dp0scripts\watch-qa\start.py" %*
set "QA_RESULT=%errorlevel%"
echo.
echo Exit code: %QA_RESULT%  (0 passed, 1 test failures, 2 setup error)
pause
exit /b %QA_RESULT%
