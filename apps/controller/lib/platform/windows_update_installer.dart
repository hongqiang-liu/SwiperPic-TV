import 'dart:io';

final class WindowsUpdateInstaller {
  static Future<String> installZip(String zipPath) async {
    final zipFile = File(zipPath);
    if (!zipFile.existsSync()) {
      throw const FileSystemException('更新包不存在');
    }
    final stamp = DateTime.now().microsecondsSinceEpoch;
    final workDirectory = Directory(
      '${zipFile.parent.path}${Platform.pathSeparator}install-$stamp',
    );
    final stagingDirectory = Directory(
      '${workDirectory.path}${Platform.pathSeparator}staging',
    );
    await stagingDirectory.create(recursive: true);

    final expand = await Process.run('powershell.exe', <String>[
      '-NoProfile',
      '-NonInteractive',
      '-ExecutionPolicy',
      'Bypass',
      '-Command',
      'Expand-Archive -LiteralPath ${_psQuote(zipFile.absolute.path)} '
          '-DestinationPath ${_psQuote(stagingDirectory.path)} -Force',
    ]);
    if (expand.exitCode != 0) {
      throw StateError('解压更新包失败：${expand.stderr}');
    }

    final executable = File(Platform.resolvedExecutable);
    final executableName = executable.uri.pathSegments.last;
    final stagedExecutable = File(
      '${stagingDirectory.path}${Platform.pathSeparator}$executableName',
    );
    if (!stagedExecutable.existsSync()) {
      throw StateError('更新包缺少 $executableName');
    }

    final scriptFile = File(
      '${workDirectory.path}${Platform.pathSeparator}apply-update.ps1',
    );
    await scriptFile.writeAsString(_updaterScript, flush: true);
    await Process.start('powershell.exe', <String>[
      '-NoProfile',
      '-NonInteractive',
      '-ExecutionPolicy',
      'Bypass',
      '-WindowStyle',
      'Hidden',
      '-File',
      scriptFile.path,
      '-WaitProcessId',
      '$pid',
      '-StagingDirectory',
      stagingDirectory.path,
      '-ApplicationDirectory',
      executable.parent.absolute.path,
      '-ExecutablePath',
      executable.absolute.path,
      '-WorkDirectory',
      workDirectory.path,
    ], mode: ProcessStartMode.detached);
    return 'restarting';
  }

  static String _psQuote(String value) => "'${value.replaceAll("'", "''")}'";
}

const String _updaterScript = r'''
param(
  [Parameter(Mandatory=$true)][int]$WaitProcessId,
  [Parameter(Mandatory=$true)][string]$StagingDirectory,
  [Parameter(Mandatory=$true)][string]$ApplicationDirectory,
  [Parameter(Mandatory=$true)][string]$ExecutablePath,
  [Parameter(Mandatory=$true)][string]$WorkDirectory
)
$ErrorActionPreference = 'Stop'
try {
  try {
    Wait-Process -Id $WaitProcessId -Timeout 120 -ErrorAction SilentlyContinue
  } catch {
  }
  Start-Sleep -Milliseconds 800
  $robocopy = Join-Path $env:SystemRoot 'System32\robocopy.exe'
  & $robocopy $StagingDirectory $ApplicationDirectory /E /IS /R:3 /W:1 /NFL /NDL /NJH /NJS /NC /NS /NP | Out-Null
  if ($LASTEXITCODE -ge 8) {
    exit $LASTEXITCODE
  }
  Start-Process -FilePath $ExecutablePath -WorkingDirectory $ApplicationDirectory
} finally {
  Start-Sleep -Milliseconds 500
  Remove-Item -LiteralPath $WorkDirectory -Recurse -Force -ErrorAction SilentlyContinue
}
''';
