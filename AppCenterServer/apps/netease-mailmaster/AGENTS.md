# NetEase Mail Master

The [Windows 32-bit enhanced edition](https://dashi.163.com/download.html) is a Chromium-style installer containing a packed 7z resource. Preserve the original installer in the package. The [version lock](versions/5.8.1.1011.json) describes the exact resource range, inner archive, program directory and executable. The download URL rolls forward. Rebuilding this revision requires the original 5.8.1.1011 installer. Recheck the layout, PE version, icon, license and file associations before updating.

Use [install.py](install.py) to inspect the PE for packaging and to unpack the program on the headset at install or upgrade. Never run setup.exe or the installer. Keep the versioned DLL directory beside mailmaster.exe. Remove only the files the helper installed. Keep Wine, mail profiles and downloads outside the transaction.

The [store entry](app.json) launches the program through WoW64. The [desktop adapter](open.py) additionally maps local message files to the Wine Z drive and passes mailto links to the same executable. Do not change user defaults or register internal web resource URLs as external handlers.
