// Built only in the isolated Windows job, next to an installed copy.
using System;
using System.IO;
using System.Diagnostics;
using System.Reflection;
using System.Linq;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Web.WebView2.WinForms;

internal static class InstalledDesktopChecks {
    static readonly BindingFlags Members=BindingFlags.Instance|BindingFlags.Public|BindingFlags.NonPublic;
    static readonly string Root=Path.Combine(Path.GetTempPath(),Guid.NewGuid().ToString("N"));
    static object Make(Type type,params object[] args) {
        return Activator.CreateInstance(type,Members,null,args,null);
    }
    static void Check(bool state,string name) {
        if(!state)throw new InvalidOperationException(name);
    }
    static async Task Launch(WebView2 page,string code) {
        var before=Process.GetProcessesByName("notepad").Select(p=>p.Id).ToArray();
        await page.ExecuteScriptAsync("document.getElementById('code').value='"+code+"';document.querySelector('.dialer .primary').click()");
        for(int n=0;n<50;n++) {
            await Task.Delay(150);
            var app=Process.GetProcessesByName("notepad").FirstOrDefault(p=>!before.Contains(p.Id));
            if(app==null)continue;
            try {
                app.WaitForInputIdle(4000);
                if(code=="55442")Check(app.MainWindowTitle.Contains("THFixture"),"wrong file");
            } finally {
                if(!app.HasExited){app.CloseMainWindow();if(!app.WaitForExit(3000))app.Kill();}
                app.Dispose();
            }
            return;
        }
        throw new InvalidOperationException("personal command launch "+code);
    }
    static async Task Run(WebView2 page,string fixture,string script) {
        await Launch(page,"55441");
        await Launch(page,"55442");
        File.Delete(fixture);
        await page.ExecuteScriptAsync("document.querySelector('.dialer .primary').click()");
        for(int n=0;n<50;n++) {
            if(await page.ExecuteScriptAsync("!document.getElementById('notice').hidden && document.getElementById('notice').innerText.includes('دسترسی')")=="true")break;
            Check(n<49,"missing target error not displayed");
            await Task.Delay(100);
        }
        Console.WriteLine("PASS: installed Windows dialer launches local app and document offline, reports deleted target");
        await page.ExecuteScriptAsync(script);
        string state="";
        for(int i=0;i<110;i++){
            await Task.Delay(250);
            state=await page.ExecuteScriptAsync("window.loopResult");
            if(state=="\"live\"")break;
            Check(!state.Contains("error "),state);
        }
        Check(state=="\"live\"","audio "+state);
        await page.ExecuteScriptAsync("window.endLoop()");
        Console.WriteLine("PASS: isolated WebView2 session received live RTP in both directions");
    }
    [STAThread] public static int Main(string[] args) {
        Directory.CreateDirectory(Root);
        var app=Assembly.LoadFrom(Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"TelefonHooshmand.exe"));
        var vaultType=app.GetType("TelefonHooshmand.Vault",true);
        object vault=Make(vaultType,Root);
        string fixture=Path.Combine(Root,"THFixture.txt");
        File.WriteAllText(fixture,"Offline local file");
        var entries=new System.Collections.Generic.Dictionary<string,object>();
        entries.Add("55441",new {path=Path.Combine(Environment.SystemDirectory,"notepad.exe"),app=true});
        entries.Add("55442",new {path=fixture,app=false});
        vaultType.GetMethod("Save",Members).Invoke(vault,new object[]{"commands",new JavaScriptSerializer().Serialize(entries)});
        Application.EnableVisualStyles();
        var form=(Form)Make(app.GetType("TelefonHooshmand.Desktop",true),Root,Make(vaultType,Root),true);
        int result=1;
        bool started=false;
        form.FormClosing+=(sender,e)=>{
            if(started||Environment.ExitCode!=0)return;
            started=true;
            e.Cancel=true; // The installed offline smoke mode exits on the ready event.
            form.BeginInvoke(new Action(async()=>{
                try {
                    await Run((WebView2)form.Controls[0],fixture,File.ReadAllText(args[0]));
                    result=0;
                }catch(Exception err){Console.Error.WriteLine(err);}
                finally{form.Close();}
            }));
        };
        Application.Run(form);
        return result;
    }
}
