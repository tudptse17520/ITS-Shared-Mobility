@echo off
setlocal
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
title ITS-Shared-Mobility Control Panel
color 0B
cls
echo ==============================================================================
echo         ITS-SHARED-MOBILITY - HE THONG CHO THUE PHUONG TIEN CHIA SE
echo ==============================================================================
echo.
echo  Dang khoi dong cac dich vu...
echo.
echo  [1/2] Khoi dong Spring Boot Backend (JDK 17+) tai cong 8080...
start "ITS Backend Server" /D "%~dp0backend" cmd /k "chcp 65001 >nul && call mvnw.cmd spring-boot:run"

echo  [2/2] Khoi dong Web Admin (Next.js + VietMap) tai cong 3000...
start "ITS Web Admin" /D "%~dp0frontend" cmd /k "npm run dev"

echo.
echo ==============================================================================
echo  Cac tien trinh dang khoi dong. Kiem tra trang thai tai dia chi ben duoi.
echo.
echo  - Web Admin URL : http://localhost:3000
echo  - Fleet Map IoT : http://localhost:3000/admin/fleet-map
echo  - Backend API   : http://localhost:8080/api/v1
echo  - API readiness : http://localhost:8080/actuator/health/readiness
echo  - Swagger Docs  : http://localhost:8080/swagger-ui/index.html
echo  - Mobile App    : Mo thu muc mobile-android/ trong Android Studio
echo.
echo ==============================================================================
echo.
pause

