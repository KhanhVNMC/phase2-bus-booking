@echo off
setlocal
pushd "%~dp0" || exit /b 1
if /i "%~1"=="down" goto down
if not "%~1"=="" if /i not "%~1"=="up" if /i not "%~1"=="check" (
    echo Usage: run-local.bat [up^|check^|down]
    goto fail
)
docker compose version >nul || goto fail
if exist .env goto validate
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $rng=[Security.Cryptography.RandomNumberGenerator]::Create(); $lines=Get-Content .env.docker.example | ForEach-Object { if ($_ -match '^(DB_PASSWORD|JWT_SECRET|EMAIL_OTP_SECRET|PSP_WEBHOOK_SECRET)=') { $bytes=New-Object byte[] 32; $rng.GetBytes($bytes); $Matches[1]+'='+[Convert]::ToBase64String($bytes) } else { $_ } }; $lines | Out-File .env -Encoding ascii -NoClobber" || goto fail
echo Created .env for local use.
:validate
findstr /B /C:"DB_PASSWORD=CHANGE_ME" /C:"JWT_SECRET=REPLACE_WITH_" /C:"EMAIL_OTP_SECRET=REPLACE_WITH_" /C:"PSP_WEBHOOK_SECRET=REPLACE_WITH_" .env >nul && (
    echo Replace the placeholder credentials in .env first.
    goto fail
)
docker compose config --quiet || goto fail
if /i "%~1"=="check" (
    echo Compose configuration OK.
    goto success
)
where curl.exe >nul || goto fail
docker compose up -d --build || goto fail
set "api="
for /f "delims=" %%A in ('docker compose port nginx 80') do set "api=%%A"
if not defined api goto fail
echo Waiting for http://%api%/api/health
for /L %%I in (1,1,90) do (
    curl.exe -fs --max-time 2 "http://%api%/api/health" >nul && goto ready
    timeout /t 2 /nobreak >nul
)
echo API did not become ready. Run docker compose logs backend nginx
goto fail
:ready
echo API ready at http://%api%/api/health
for /f "delims=" %%A in ('docker compose port mailpit 8025') do echo Mailpit at http://%%A
goto success
:down
docker compose down || goto fail
:success
popd
exit /b 0
:fail
popd
exit /b 1
