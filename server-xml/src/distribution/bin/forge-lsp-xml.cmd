@echo off
REM forge-lsp-xml — script de lancement du serveur de langage xml de forge-lsp
REM (Windows : java du PATH, JDK 17 requis ; JAVA_OPTS non cité, plusieurs mots possibles).
setlocal

set "REP=%~dp0.."

if not defined JAVA_OPTS set "JAVA_OPTS="

java %JAVA_OPTS% -jar "%REP%\lib\forge-lsp-xml.jar" %*

endlocal
