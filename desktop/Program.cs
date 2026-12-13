using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Net.Http;
using System.Security.Cryptography;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace TelefonHooshmand
{
    internal static class Program
    {
        [STAThread] static int Main(string[] args)
        {
            if(args.Contains("--self-test")) return Tests();
            using(var single=new Mutex(true,@"Local\TelefonHooshmand.Desktop",out bool acquired))
            {
                if(!acquired) return 1;
                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                var dir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"TelefonHooshmand");
                try {
                    var vault=new Vault(dir);
                    if(!vault.Unlock()) return 1;
                    Application.Run(new Desktop(dir,vault,args.Contains("--test-window")));
                    return Environment.ExitCode;
                } catch { MessageBox.Show("باز کردن اطلاعات محافظت‌شده ممکن نیست."); return 2; }
            }
        }

        static int Tests()
        {
            string dir=Path.Combine(Path.GetTempPath(),Guid.NewGuid().ToString("N"));
            try {
                var store=new Vault(dir);
                store.Set("test-password-درست");
                if(!store.Enabled || store.Verify("bad") || !new Vault(dir).Verify("test-password-درست")) return 1;
                for(int i=0;i<5;i++) if(store.Verify("bad")) return 2;
                if(new Vault(dir).Verify("test-password-درست")) return 3;
                if(Desktop.Valid("110") || Desktop.Valid("#112") || Desktop.Valid("1395") || !Desktop.Valid("5454"))return 4;
                if(Desktop.FileOK("a.apk") || Desktop.FileOK("file.cmd") || !Desktop.FileOK("a.pdf"))return 5;
                return 0;
            } finally { if(Directory.Exists(dir)) Directory.Delete(dir,true); }
        }
    }

    internal sealed class Desktop : Form
    {
        const string Origin="https://telefon.invalid";
        const string Start=Origin+"/index.html";
        readonly JavaScriptSerializer json=new JavaScriptSerializer {MaxJsonLength=9000000,RecursionLimit=20};
        readonly Vault vault;
        readonly WebView2 web=new WebView2 {Dock=DockStyle.Fill,AllowExternalDrop=false};
        readonly Dictionary<string,string> apps=new Dictionary<string,string>();
        readonly Dictionary<string,string> builtins=new Dictionary<string,string>{
            ["100"]="ms-settings:",["101"]="ms-settings:network-wifi",["102"]="ms-settings:bluetooth",
            ["103"]="ms-settings:network-status",["104"]="ms-settings:display",["105"]="ms-settings:sound",
            ["106"]="ms-settings:dateandtime",["108"]="ms-settings:privacy-location",["111"]="ms-settings:appsfeatures",
            ["113"]="microsoft.windows.camera:",["114"]="calculator:",["115"]="https://www.google.com/",
            ["117"]="outlookcal:",["118"]="ms-settings:easeofaccess",["119"]="ms-settings:regionlanguage",
            ["120"]="ms-settings:storagesense",["123"]=Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),
            ["124"]=Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),["126"]="mailto:",["127"]="bingmaps:"
        };
        bool test;
        static readonly string AppVersion=Application.ProductVersion.Split('+')[0];
        static readonly int AppBuild=Math.Max(1,FileVersionInfo.GetVersionInfo(Application.ExecutablePath).FilePrivatePart);
        internal sealed class HistoryRow {
            public string code {get;set;}
            public long at {get;set;}
        }
        public Desktop(string dir,Vault vault,bool test)
        {
            this.vault=vault;
            this.test=test;
            Text="تلفن هوشمند";
            BackColor=Color.FromArgb(12,12,16);
            MinimumSize=new Size(400,580);
            Size=new Size(670,840);
            StartPosition=FormStartPosition.CenterScreen;
            Controls.Add(web);
            Shown+=async (sender,ev)=>{
                try {
                    var env=await CoreWebView2Environment.CreateAsync(null,Path.Combine(dir,"WebView"));
                    await web.EnsureCoreWebView2Async(env);
                    var core=web.CoreWebView2;
                    core.Settings.AreDevToolsEnabled=false;
                    core.Settings.AreHostObjectsAllowed=false;
                    core.Settings.IsPasswordAutosaveEnabled=false;
                    core.Settings.IsGeneralAutofillEnabled=false;
                    core.Settings.AreDefaultContextMenusEnabled=false;
                    core.Settings.AreBrowserAcceleratorKeysEnabled=false;
                    core.SetVirtualHostNameToFolderMapping("telefon.invalid",Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"native"),CoreWebView2HostResourceAccessKind.Deny);
                    core.NavigationStarting+=(s,e)=>{e.Cancel=e.Uri!=Start;};
                    core.NewWindowRequested+=(s,e)=>{e.Handled=true;};
                    core.DownloadStarting+=(s,e)=>{e.Cancel=true;};
                    core.PermissionRequested+=(s,e)=>{
                        e.SavesInProfile=false;
                        e.State=e.PermissionKind==CoreWebView2PermissionKind.Microphone && e.Uri.StartsWith(Origin+"/",StringComparison.Ordinal)
                            && MessageBox.Show(this,"دسترسی به میکروفون برای مکالمه؟",Text,MessageBoxButtons.YesNo)==DialogResult.Yes
                            ? CoreWebView2PermissionState.Allow : CoreWebView2PermissionState.Deny;
                    };
                    core.WebMessageReceived+=Message;
                    core.Navigate(Start);
                } catch {
                    Environment.ExitCode=3;
                    if(!test)MessageBox.Show("برای اجرای برنامه، نصب Microsoft Edge WebView2 Runtime ضروری است.");
                    Close();
                }
            };
        }

        internal sealed class Request
        {
            public int id {get;set;}
            public string op {get;set;}
            public string value {get;set;}
            public string code {get;set;}
            public string previous {get;set;}
        }

        internal sealed class Target
        {
            public string path {get;set;}
            public bool app {get;set;}
        }

        internal static bool Valid(string code) =>
            Regex.IsMatch(code??"",@"\A[0-9*#]{1,12}\z") && Regex.IsMatch(code,@"[0-9]") &&
            !Regex.IsMatch(code.Replace("*","").Replace("#",""),@"^(86|1395|1(0[0-9]|1[0-9]|2[0-7])|911|999|000|112|115|125|190|197|9999|9112)$");
        internal static bool FileOK(string name)=>Regex.IsMatch(Path.GetExtension(name),@"^\.(pdf|jpg|jpeg|webp|png|gif|mp4|mov|mp3|wav|ogg|txt|docx|xlsx|pptx|mkv|flac|csv|odt|webm|bmp|m4a)$",RegexOptions.IgnoreCase);
        static bool Local(string path)=>!string.IsNullOrEmpty(path) && Regex.IsMatch(path,@"^[A-Za-z]:\\[^:]+$") && File.Exists(path);
        Dictionary<string,Target> Commands()
        {
            string saved=vault.Read("commands");
            return saved=="" ? new Dictionary<string,Target>() : json.Deserialize<Dictionary<string,Target>>(saved);
        }
        static void StartFile(string path)=>Process.Start(new ProcessStartInfo(path){UseShellExecute=true});
        static void SaveAtomic(string path,byte[] data)
        {
            string temp=Path.Combine(Path.GetDirectoryName(Path.GetFullPath(path)),Guid.NewGuid().ToString("N")+".download");
            try {
                using(var fs=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None)){
                    fs.Write(data,0,data.Length);fs.Flush(true);
                }
                if(File.Exists(path))File.Replace(temp,path,null);
                else File.Move(temp,path);
            } finally { if(File.Exists(temp))File.Delete(temp); }
        }
        static string IconData(string path)
        {
            using(var icon=System.Drawing.Icon.ExtractAssociatedIcon(path))
            using(var bitmap=icon.ToBitmap())
            using(var buffer=new MemoryStream()){
                bitmap.Save(buffer,ImageFormat.Png);
                return Convert.ToBase64String(buffer.ToArray());
            }
        }

        object ListApps()
        {
            apps.Clear();
            var items=new List<object>();
            dynamic shell=Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell"));
            foreach(var folder in new[]{Environment.SpecialFolder.Programs,Environment.SpecialFolder.CommonPrograms})
            {
                string dir=Environment.GetFolderPath(folder);
                if(!Directory.Exists(dir)) continue;
                foreach(string link in Directory.EnumerateFiles(dir,"*.lnk",SearchOption.AllDirectories).Take(1000)){
                    try {
                        dynamic shortcut=shell.CreateShortcut(link);
                        string path=shortcut.TargetPath;
                        if(!Local(path) || !path.EndsWith(".exe",StringComparison.OrdinalIgnoreCase) || apps.ContainsValue(path)
                            || !string.IsNullOrWhiteSpace((string)shortcut.Arguments))continue;
                        string key=Guid.NewGuid().ToString("N");
                        apps.Add(key,path);
                        items.Add(new {key,label=Path.GetFileNameWithoutExtension(link),icon=IconData(path)});
                    } catch { continue; }
                }
            }
            return items;
        }

        object DispatchRequest(Request r)
        {
            string value=r.value??"";
            switch(r.op) {
                case "boot":
                    return new {locked=vault.Enabled,testing=test,session=vault.Read("membership"),identity=vault.Read("identity"),
                        settings=vault.Read("settings"),history=vault.Read("history"),version=AppVersion,build=AppBuild};
                case "history":
                    if(value.Length>16384)throw new ArgumentException();
                    var history=json.Deserialize<HistoryRow[]>(value);
                    if(history==null||history.Length>100||history.Any(x=>x==null||
                        !Regex.IsMatch(x.code??"",@"\A[0-9*#]{1,12}\z")||
                        x.at<0||x.at>253402300799999L))throw new ArgumentException();
                    vault.Save("history",json.Serialize(history));return true;
                case "call":return true;
                case "ready":
                    if(test) BeginInvoke(new Action(Close));
                    return true;
                case "lock": return vault.Configure(value=="disable");
                case "membership":case "settings":case "identity":
                    if(value.Length>65536)throw new ArgumentException();
                    vault.Save(r.op,value);return true;
                case "backup":
                    using(var s=new SaveFileDialog { Filter="Settings|*.json",FileName="Telefon-settings.json" }){
                        if(s.ShowDialog()!=DialogResult.OK)return false;
                        File.WriteAllText(s.FileName,vault.Read("settings"));return true;
                    }
                case "restore":
                    using(var o=new OpenFileDialog{Filter="Settings|*.json"}){
                        if(o.ShowDialog()!=DialogResult.OK||new FileInfo(o.FileName).Length>65536)return "";
                        return File.ReadAllText(o.FileName);
                    }
                case "apps":return ListApps();
                case "system":
                    if(value=="122"){System.Media.SystemSounds.Beep.Play();return true;}
                    if(!builtins.TryGetValue(value,out var action))throw new ArgumentException();
                    StartFile(action);return true;
                case "saveFile":
                    if(!Regex.IsMatch(r.code??"",@"\A[\p{L}\d _.-]{1,120}\z") || !FileOK(r.code))throw new ArgumentException();
                    using(var s=new SaveFileDialog{FileName=r.code,Filter="File|*"+Path.GetExtension(r.code)}){
                        if(s.ShowDialog()!=DialogResult.OK || !FileOK(s.FileName))return false;
                        var bytes=Convert.FromBase64String(value);
                        if(bytes.Length<1||bytes.Length>3145728)throw new InvalidDataException();
                        SaveAtomic(s.FileName,bytes);return true;
                    }
            }
            var entries=Commands();
            if(r.op=="commands")return entries.Select(e=>new {code=e.Key,label=Path.GetFileName(e.Value.path),app=e.Value.app}).ToArray();
            if(!Valid(r.code))throw new ArgumentException();
            switch(r.op) {
                case "addApp":case "addFile":
                    if(entries.ContainsKey(r.code) && r.code!=r.previous)throw new ArgumentException();
                    bool isApp=r.op=="addApp";
                    string path;
                    if(isApp && value!=""){path=apps[value];}
                    else using(var pick=new OpenFileDialog{Filter=isApp?"Applications|*.exe":"Documents & media|*.pdf;*.jpg;*.jpeg;*.png;*.gif;*.txt;*.mp4;*.mp3;*.docx;*.xlsx;*.pptx;*.wav;*.ogg;*.m4a;*.webm;*.mkv;*.bmp;*.mov;*.flac;*.csv;*.odt;*.webp",Multiselect=false}){
                        if(pick.ShowDialog()!=DialogResult.OK)return false;
                        path=pick.FileName;
                    }
                    if(!Local(path)||(isApp?!path.EndsWith(".exe",StringComparison.OrdinalIgnoreCase):!FileOK(path)))throw new ArgumentException();
                    if(!string.IsNullOrEmpty(r.previous))entries.Remove(r.previous);
                    entries[r.code]=new Target{path=path,app=isApp};break;
                case "remove":entries.Remove(r.code);break;
                case "launch":
                    var t=entries[r.code];
                    if(!Local(t.path)||(t.app?!t.path.EndsWith(".exe",StringComparison.OrdinalIgnoreCase):!FileOK(t.path)))throw new ArgumentException();
                    StartFile(t.path);return true;
                default:throw new ArgumentException();
            }
            vault.Save("commands",json.Serialize(entries));
            return true;
        }

        internal sealed class Download {
            public string sha256 {get;set;}
            public int bytes {get;set;}
            public string installation {get;set;}
            public string channel {get;set;}
        }

        async Task<bool> DownloadUpdate(string input)
        {
            var r=json.Deserialize<Download>(input);
            if(r.bytes<65536||r.bytes>16777216||!Guid.TryParse(r.installation,out _)||
               !Regex.IsMatch(r.sha256??"",@"\A[a-f0-9]{64}\z"))throw new ArgumentException();
            using(var handler=new HttpClientHandler{AllowAutoRedirect=false})
            using(var http=new HttpClient(handler){MaxResponseContentBufferSize=16777216,Timeout=TimeSpan.FromSeconds(90)})
            using(var payload=new StringContent(json.Serialize(new {action="download",r.sha256,r.installation,r.channel}),
                  System.Text.Encoding.UTF8,"application/json")){
                http.DefaultRequestHeaders.Add("apikey","sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW");
                using(var resp=await http.PostAsync("https://efibfevyiepkwpnobaro.supabase.co/functions/v1/th-windows",payload)){
                    resp.EnsureSuccessStatusCode();
                    byte[] data=await resp.Content.ReadAsByteArrayAsync();
                    using(var sha=SHA256.Create()){
                        if(data.Length!=r.bytes||BitConverter.ToString(sha.ComputeHash(data)).Replace("-","").ToLowerInvariant()!=r.sha256)
                            throw new InvalidDataException();
                    }
                    using(var dialog=new SaveFileDialog{FileName="TelefonHooshmand-x64.exe",Filter="Installer|*.exe"}){
                        if(dialog.ShowDialog(this)!=DialogResult.OK||!dialog.FileName.EndsWith(".exe",StringComparison.OrdinalIgnoreCase))return false;
                        SaveAtomic(dialog.FileName,data);return true;
                    }
                }
            }
        }

        async void Message(object sender, CoreWebView2WebMessageReceivedEventArgs args)
        {
            if(args.Source!=Start||web.CoreWebView2.Source!=Start)return;
            Request req=null;
            object result;
            try {
                req=json.Deserialize<Request>(args.WebMessageAsJson);
                result=new {id=req.id,value=req.op=="updates"?(object)await DownloadUpdate(req.value):DispatchRequest(req)};
            }catch {result=new {id=req?.id,error="عملیات انجام نشد. دسترسی و وجود فایل یا برنامه را بررسی کنید."};}
            if(!IsDisposed && web.CoreWebView2.Source==Start)web.CoreWebView2.PostWebMessageAsJson(json.Serialize(result));
        }
    }
}
