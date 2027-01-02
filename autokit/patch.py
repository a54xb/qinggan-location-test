#!/usr/bin/env python3
import re
import shutil
import sys
from pathlib import Path

if len(sys.argv) != 3:
    raise SystemExit("usage: patch.py UPSTREAM_REWORK_DIR OUTPUT_DIR")

upstream = Path(sys.argv[1]).resolve()
out = Path(sys.argv[2]).resolve()
base = upstream / "apktool_out"
real = upstream / "smali_real"
extra = upstream / "smali_extra"
stub_source = upstream / "autokit_repack" / "smali" / "com" / "stub" / "StubApp.smali"

for p in (base, real, extra, stub_source):
    if not p.exists():
        raise SystemExit("required upstream source missing: " + str(p))

if out.exists():
    shutil.rmtree(out)
shutil.copytree(base, out)

for name in ("smali", "smali_classes2", "smali_classes3"):
    p = out / name
    if p.exists():
        shutil.rmtree(p)

shutil.copytree(real, out / "smali")
shutil.copytree(extra, out / "smali_classes2")

stub_dir = out / "smali" / "com" / "stub"
stub_dir.mkdir(parents=True, exist_ok=True)
shutil.copy2(stub_source, stub_dir / "StubApp.smali")

def replace_once(path, old, new, description):
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"{description}: expected exactly one match in {path}, got {count}")
    path.write_text(text.replace(old, new, 1), encoding="utf-8")

def append_method(path, method, description):
    text = path.read_text(encoding="utf-8")
    signature = next((line.strip() for line in method.splitlines() if line.strip()), "")
    if signature and signature in text:
        raise SystemExit(f"{description}: method already present in {path}")
    path.write_text(text.rstrip() + "\n\n" + method.strip() + "\n", encoding="utf-8")

# Remove only the Jiagu attachBaseContext bootstrap; keep AutoKit's real ARM native libraries.
app_smali = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "MyApplication.smali"
replace_once(
    app_smali,
    "    invoke-static {p0}, Lc/m/a;->l(Landroid/content/Context;)V",
    "    nop",
    "disable Jiagu bootstrap"
)

# Test package uses a different signing key; bypass only this signature gate.
jni_smali = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "util" / "JniTools.smali"
replace_once(
    jni_smali,
    ".method public static native checkSignature(Ljava/lang/String;)Z\n.end method",
    ".method public static checkSignature(Ljava/lang/String;)Z\n    .registers 1\n    const/4 v0, 0x1\n    return v0\n.end method",
    "test-package signature gate"
)

# Add a public entry inside BoxProtocol so all framing, session crypto and USB writes remain native to AutoKit.
protocol_smali = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "BoxInterface" / "f.smali"
append_method(protocol_smali, """
.method public sendGnssData([B)Z
    .registers 4
    if-eqz p1, :cond_gnss_fail
    array-length v0, p1
    if-lez v0, :cond_gnss_fail
    const/16 v1, 0x29
    invoke-direct {p0, v1, p1, v0}, Lcn/manstep/phonemirrorBox/BoxInterface/f;->B0(I[BI)Z
    move-result v0
    return v0
    :cond_gnss_fail
    const/4 v0, 0x0
    return v0
.end method
""", "BoxProtocol GNSS send wrapper")

# Gate the send on USB connectivity and active CarPlay mode. B0 then checks AutoKit's open state.
manager_smali = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "BoxInterface" / "d.smali"
append_method(manager_smali, """
.method public static sendGnssData([B)Z
    .registers 3
    if-eqz p0, :cond_gnss_manager_fail
    invoke-static {}, Lcn/manstep/phonemirrorBox/BoxInterface/d;->i()Z
    move-result v0
    if-eqz v0, :cond_gnss_manager_fail
    invoke-static {}, Lcn/manstep/phonemirrorBox/BoxInterface/d;->x()Z
    move-result v0
    if-eqz v0, :cond_gnss_manager_fail
    sget-object v0, Lcn/manstep/phonemirrorBox/BoxInterface/d;->l:Lcn/manstep/phonemirrorBox/BoxInterface/f;
    if-eqz v0, :cond_gnss_manager_fail
    invoke-virtual {v0, p0}, Lcn/manstep/phonemirrorBox/BoxInterface/f;->sendGnssData([B)Z
    move-result v0
    return v0
    :cond_gnss_manager_fail
    const/4 v0, 0x0
    return v0
.end method
""", "AdapterManager GNSS send wrapper")

# Start the Binder bridge with AutoKit's existing lifecycle service.
auto_start = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "AutoStartService.smali"
replace_once(
    auto_start,
    "    invoke-direct {p0}, Lcn/manstep/phonemirrorBox/AutoStartService;->E()V\n\n    return-void\n.end method",
    "    invoke-direct {p0}, Lcn/manstep/phonemirrorBox/AutoStartService;->E()V\n\n"
    "    new-instance v0, Landroid/content/Intent;\n"
    "    const-class v1, Lcn/manstep/phonemirrorBox/gnss/GnssBridgeService;\n"
    "    invoke-direct {v0, p0, v1}, Landroid/content/Intent;-><init>(Landroid/content/Context;Ljava/lang/Class;)V\n"
    "    invoke-virtual {p0, v0}, Landroid/app/Service;->startService(Landroid/content/Intent;)Landroid/content/ComponentName;\n\n"
    "    return-void\n.end method",
    "start GNSS bridge service"
)

# Reuse AutoKit's own assist ball, changing only idle opacity, tap action and screen bounds.
float_smali = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "floatwindow" / "f.smali"
float_text = float_smali.read_text(encoding="utf-8")
float_text, alpha_count = re.subn(r"const v1, 0x3f19999a\s+# 0\.6f", "const v1, 0x3ecccccd    # 0.4f", float_text, count=1)
if alpha_count != 1:
    raise SystemExit("floating ball idle alpha patch failed")
tap_old = "invoke-virtual {p1, v0}, Lcn/manstep/phonemirrorBox/floatwindow/e;->s(Landroid/content/Context;)V"
tap_new = "invoke-static {v0}, Lcn/manstep/phonemirrorBox/gnss/QuickChoiceActivity;->launch(Landroid/content/Context;)V"
if float_text.count(tap_old) != 1:
    raise SystemExit("floating ball tap patch expected one target")
float_text = float_text.replace(tap_old, tap_new, 1)

clamp_call = "    invoke-direct {p0}, Lcn/manstep/phonemirrorBox/floatwindow/f;->n()V\n\n"
clamp_anchor = ":cond_41\n    iget-object v0, p0, Lcn/manstep/phonemirrorBox/floatwindow/f;->b:Landroid/view/WindowManager;"
if float_text.count(clamp_anchor) != 1:
    raise SystemExit("floating ball clamp insertion point not found")
float_text = float_text.replace(clamp_anchor, ":cond_41\n" + clamp_call + "    iget-object v0, p0, Lcn/manstep/phonemirrorBox/floatwindow/f;->b:Landroid/view/WindowManager;", 1)
clamp_method = """
.method private n()V
    .registers 8
    iget-object v0, p0, Lcn/manstep/phonemirrorBox/floatwindow/f;->c:Landroid/view/WindowManager$LayoutParams;
    iget-object v1, p0, Lcn/manstep/phonemirrorBox/floatwindow/f;->b:Landroid/view/WindowManager;
    invoke-interface {v1}, Landroid/view/WindowManager;->getDefaultDisplay()Landroid/view/Display;
    move-result-object v1
    new-instance v2, Landroid/graphics/Point;
    invoke-direct {v2}, Landroid/graphics/Point;-><init>()V
    invoke-virtual {v1, v2}, Landroid/view/Display;->getSize(Landroid/graphics/Point;)V
    iget v3, v2, Landroid/graphics/Point;->x:I
    invoke-virtual {p0}, Landroid/view/View;->getWidth()I
    move-result v4
    sub-int/2addr v3, v4
    if-gez v3, :cond_gnss_max_x_ready
    const/4 v3, 0x0
    :cond_gnss_max_x_ready
    iget v4, v0, Landroid/view/WindowManager$LayoutParams;->x:I
    if-le v4, v3, :cond_gnss_x_done
    iput v3, v0, Landroid/view/WindowManager$LayoutParams;->x:I
    :cond_gnss_x_done
    iget v3, v2, Landroid/graphics/Point;->y:I
    invoke-virtual {p0}, Landroid/view/View;->getHeight()I
    move-result v4
    sub-int/2addr v3, v4
    if-gez v3, :cond_gnss_max_y_ready
    const/4 v3, 0x0
    :cond_gnss_max_y_ready
    iget v4, v0, Landroid/view/WindowManager$LayoutParams;->y:I
    if-le v4, v3, :cond_gnss_y_done
    iput v3, v0, Landroid/view/WindowManager$LayoutParams;->y:I
    :cond_gnss_y_done
    return-void
.end method
"""
if ".method private n()V" in float_text:
    raise SystemExit("floating ball clamp method already exists")
float_text = float_text.rstrip() + "\n\n" + clamp_method.strip() + "\n"
float_smali.write_text(float_text, encoding="utf-8")

# Prevent the 500ms AutoKit ball timer from re-showing the ball over the two-choice screen.
ball_timer = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "floatwindow" / "FloatWindowService$g.smali"
timer_text = ball_timer.read_text(encoding="utf-8")
timer_pattern = re.compile(
    r"(:cond_f\\s+(?:\\.line \\d+\\s+)?)(    iget-object v0, p0, Lcn/manstep/phonemirrorBox/floatwindow/FloatWindowService\\$g;->b:Lcn/manstep/phonemirrorBox/floatwindow/FloatWindowService;)"
)
timer_insert = (
    "    invoke-static {}, Lcn/manstep/phonemirrorBox/gnss/QuickChoiceActivity;->isOpen()Z\\n"
    "    move-result v0\\n"
    "    if-eqz v0, :cond_gnss_choice_closed\\n"
    "    return-void\\n"
    "    :cond_gnss_choice_closed\\n"
)
timer_text, timer_count = timer_pattern.subn(
    lambda match: match.group(1) + timer_insert + match.group(2),
    timer_text,
    count=1
)
if timer_count != 1:
    raise SystemExit("suppress ball timer while quick-choice screen is open: target not found")
ball_timer.write_text(timer_text, encoding="utf-8")

# Prevent AutoKit's position refresh from snapping the button to the right edge.
manager_float = out / "smali" / "cn" / "manstep" / "phonemirrorBox" / "floatwindow" / "e.smali"
manager_text = manager_float.read_text(encoding="utf-8")
if "const v4, 0x800005" not in manager_text:
    raise SystemExit("floating manager right-gravity constant not found")
manager_text = manager_text.replace("const v4, 0x800005", "const v4, 0x800003", 1)
manager_float.write_text(manager_text, encoding="utf-8")

# Test package can coexist with stock AutoKit. Update authorities and hard-coded FileProvider use.
old_package = "cn.manstep.phonemirrorBox"
new_package = "cn.manstep.phonemirrorBox.test"
for folder in (out / "smali", out / "smali_classes2"):
    for file in folder.rglob("*.smali"):
        text = file.read_text(encoding="utf-8")
        updated = text.replace(old_package + ".fileprovider", new_package + ".fileprovider")
        updated = updated.replace(old_package + ".myfileprovider", new_package + ".myfileprovider")
        if updated != text:
            file.write_text(updated, encoding="utf-8")

manifest = out / "AndroidManifest.xml"
m = manifest.read_text(encoding="utf-8")
m = m.replace('package="cn.manstep.phonemirrorBox"', 'package="cn.manstep.phonemirrorBox.test"', 1)
m = m.replace('android:name="com.stub.StubApp"', 'android:name="cn.manstep.phonemirrorBox.MyApplication"', 1)
m = m.replace('android:label="AutoKit"', 'android:label="AutoKit GNSS Test"')
m = m.replace('cn.manstep.phonemirrorBox.fileprovider', 'cn.manstep.phonemirrorBox.test.fileprovider')
m = m.replace('cn.manstep.phonemirrorBox.myfileprovider', 'cn.manstep.phonemirrorBox.test.myfileprovider')
m = m.replace('cn.manstep.phonemirrorBox.lifecycle-process', 'cn.manstep.phonemirrorBox.test.lifecycle-process')
components = '''
        <service android:enabled="true" android:exported="false" android:name="cn.manstep.phonemirrorBox.gnss.GnssBridgeService"/>
        <activity android:exported="false" android:name="cn.manstep.phonemirrorBox.gnss.QuickChoiceActivity" android:theme="@android:style/Theme.Material.NoActionBar"/>
'''
if "cn.manstep.phonemirrorBox.gnss.GnssBridgeService" in m:
    raise SystemExit("GNSS service already present in manifest")
m = m.replace("</application>", components + "    </application>", 1)
manifest.write_text(m, encoding="utf-8")

jgapp = out / "assets" / ".jgapp"
if jgapp.exists():
    jgapp.unlink()

# Remove any leftover Jiagu native payloads; preserve AutoKit's original ARM32/ARM64 libraries.
for lib in (out / "lib").rglob("libjiagu*.so") if (out / "lib").exists() else []:
    lib.unlink()

print("Prepared ARM runtime-Dex AutoKit test workspace:", out)
