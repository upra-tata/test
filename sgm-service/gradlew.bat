@echo off
setlocal

set DIRNAME=%~dp0
if "%DIRNAME%" == "" set DIRNAME=.

if defined JAVA_HOME (
    set JAVA_CMD=%JAVA_HOME%\bin\java.exe
) else (
    set JAVA_CMD=java.exe
)

"%JAVA_CMD%" -jar "%DIRNAME%gradle\wrapper\gradle-wrapper.jar" %*
endlocal
