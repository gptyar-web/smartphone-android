[Setup]
AppId=TelefonHooshmand.Desktop
AppName=Telefon Hooshmand
AppVersion=1.0.0
VersionInfoVersion=1.0.0.1
DefaultDirName={localappdata}\Programs\TelefonHooshmand
DefaultGroupName=Telefon Hooshmand
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.19041
OutputDir=out
OutputBaseFilename=TelefonHooshmand-1.0.0-x64
Compression=lzma2
SolidCompression=yes
UninstallDisplayIcon={app}\TelefonHooshmand.exe
CloseApplications=yes
[Files]
Source: "bin\Release\net48\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs; Excludes: "*.pdb"
[Icons]
Name: "{autoprograms}\Telefon Hooshmand"; Filename: "{app}\TelefonHooshmand.exe"
[Run]
Filename: "{app}\TelefonHooshmand.exe"; Description: "Telefon Hooshmand"; Flags: postinstall nowait skipifsilent
