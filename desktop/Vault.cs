using System;
using System.IO;
using System.Security.Cryptography;
using System.Web.Script.Serialization;
using System.Drawing;
using System.Windows.Forms;

namespace TelefonHooshmand
{
    internal sealed class Vault
    {
        private readonly string root;
        internal Vault(string root) { this.root = root; Directory.CreateDirectory(root); }
        internal string Read(string name)
        {
            string path = Path.Combine(root,name);
            if(!File.Exists(path)) return "";
            return System.Text.Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(path),null,DataProtectionScope.CurrentUser));
        }

        internal void Save(string name,string value)
        {
            string path = Path.Combine(root,name), temp = path + ".tmp";
            File.WriteAllBytes(temp,ProtectedData.Protect(System.Text.Encoding.UTF8.GetBytes(value),null,DataProtectionScope.CurrentUser));
            if(File.Exists(path)) File.Replace(temp,path,null);
            else File.Move(temp,path);
        }

        internal sealed class Password
        {
            public byte[] Salt { get; set; }
            public byte[] Hash { get; set; }
            public long Until { get; set; }
            public int Failures { get; set; }
        }
        private const string LockFile = "gate";
        internal bool Enabled => File.Exists(Path.Combine(root,LockFile));
        private void Commit(Password item) => Save(LockFile,new JavaScriptSerializer().Serialize(item));
        private static byte[] Derive(string value,byte[] salt)
        {
            using(var pbkdf = new Rfc2898DeriveBytes(value,salt,600000,HashAlgorithmName.SHA256))
                return pbkdf.GetBytes(32);
        }

        internal void Set(string value)
        {
            if(value.Length<8 || value.Length>128) throw new ArgumentException();
            byte[] salt=new byte[32];
            using(var rng=RandomNumberGenerator.Create()) rng.GetBytes(salt);
            Commit(new Password {Salt=salt,Hash=Derive(value,salt)});
        }

        internal bool Verify(string value)
        {
            var item=new JavaScriptSerializer().Deserialize<Password>(Read(LockFile));
            if(item.Until>DateTime.UtcNow.Ticks) return false;
            byte[] trial=Derive(value,item.Salt);
            int diff=0;
            for(int i=0;i<32;i++) diff |= trial[i]^item.Hash[i];
            Array.Clear(trial,0,trial.Length);
            item.Failures=diff==0?0:Math.Min(12,item.Failures+1);
            item.Until=item.Failures<5 ? 0 : DateTime.UtcNow.AddSeconds(30 << (item.Failures-5)).Ticks;
            Commit(item);
            return diff==0;
        }

        private string Prompt(string label)
        {
            using(var form=new Form{Text=label,ClientSize=new Size(400,110),StartPosition=FormStartPosition.CenterScreen,
                RightToLeft=RightToLeft.Yes,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false})
            {
                var field=new TextBox{Top=16,Left=20,Width=360,MaxLength=128,UseSystemPasswordChar=true,ShortcutsEnabled=false};
                var button=new Button{Text="تأیید",DialogResult=DialogResult.OK,Top=56,Left=140,Height=35,Width=120};
                form.Controls.AddRange(new Control[]{field,button});
                form.AcceptButton=button;
                return form.ShowDialog()==DialogResult.OK ? field.Text : null;
            }
        }

        internal bool Unlock()
        {
            while(Enabled)
            {
                var value=Prompt("گذرواژه تلفن هوشمند");
                if(value==null) return false;
                if(Verify(value)) return true;
                MessageBox.Show("رمز نادرست است یا باید کمی صبر کنید.");
            }
            return true;
        }

        internal bool Configure(bool disable)
        {
            if(!Unlock()) return false;
            if(disable) File.Delete(Path.Combine(root,LockFile));
            else {
                string first=Prompt("گذرواژه تازه، حداقل ۸ نویسه");
                if(first==null || first.Length<8 || first!=Prompt("تکرار گذرواژه")) return false;
                Set(first);
            }
            return true;
        }
    }
}
