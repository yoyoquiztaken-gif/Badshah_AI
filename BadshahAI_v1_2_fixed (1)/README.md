# BADSHAH AI (Android, Kotlin + Jetpack Compose)

## APK kaise banayein
**A) Android Studio (PC):** File > Open > is folder ko kholo > sync hone do > Build > Build APK(s).
APK: app/build/outputs/apk/debug/app-debug.apk -> phone mein copy karke install karo.

**B) PC nahi hai?** Is folder ko GitHub repo mein upload karo. Actions tab > "Build APK" > Run workflow.
Khatam hone par "BadshahAI-debug-apk" artifact download karo.

## Phone par pehli baar
1. App kholo > Setup card mein sab Allow karo.
2. Settings mein apna naam daalo.
3. Assistant service ON karo (mic notification dikhegi).
4. OPPO: Battery optimisation hatao, Auto-start ON, "Display pop-ups while running in background" ON.

## Gemini
Settings > Online brain mein SIRF API key paste karo. Model ka naam kuch nahi dalna, Badshah khud chal jaane wala model chun leta hai.

## Naye features (v1.1)
- Incoming call par caller ka naam bolta hai (Call screening role zaroori).
- "Tumhara developer kaun hai?" -> "Mujhe Manmohan sir ne develop kiya hai, aur mera dimag Gemini ki API key hai."
- "X ko message bhejo ki ..." -> WhatsApp chat khulti hai aur Send khud dabta hai (Accessibility ON karo). Message sirf wahi jaata hai jo "ki" ke baad bola.
- "X ko call karo" -> default SIM 1. "SIM 2 se call karo" bolne par SIM 2.
- "<gaana> bajao" -> pehle phone ke downloaded gaane, nahi mile to YouTube par seedha play. "YouTube pe <gaana> bajao" -> seedha YouTube.
- Badshah KABHI call nahi uthata. Call miss ho to bolta hai, History mein save karta hai, aur (optional) caller ko SMS bhejta hai ki WhatsApp par voice message bhej do (Settings > Calls).
- "X ko WhatsApp call karo" / "X ko WhatsApp video call karo" -> seedha WhatsApp call. WhatsApp par incoming/missed call ka naam bhi bolta hai.
- Battery 20/10/5% aur full hone par apne aap bolta hai (Assistant service ON ho tab).
- WhatsApp message padhne ke 2 second baad mic khulta hai: reply boliye (turant bhej deta hai) ya chup rahiye.
- Male voice: Settings > "Agli male voice try karo" se voice chuniye, pitch slider se gehrai.
