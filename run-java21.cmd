@echo off
setlocal

if defined JOBPILOT_JAVA_HOME set "JAVA_HOME=%JOBPILOT_JAVA_HOME%"
if not defined JAVA_HOME (
    echo Set JOBPILOT_JAVA_HOME to your JDK 21 directory, then run this script again. >&2
    pause
    exit /b 1
)
if not exist "%JAVA_HOME%\bin\java.exe" (
    echo Set JOBPILOT_JAVA_HOME to your JDK 21 directory, then run this script again. >&2
    pause
    exit /b 1
)
set "PATH=%JAVA_HOME%\bin;%PATH%"

rem No argument: clean then start the Spring Boot app. With arguments: clean + pass them through.
if "%~1"=="" (
    call "%~dp0mvnw.cmd" clean spring-boot:run
) else (
    call "%~dp0mvnw.cmd" clean %*
)

rem Capture the exit code before pause, which would overwrite it with 0.
set "MVN_EXIT=%ERRORLEVEL%"

rem Always pause at the end so the window stays open for reading startup logs
pause
exit /b %MVN_EXIT%
