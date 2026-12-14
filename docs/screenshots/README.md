# Screenshots

Used by the main README: `01-home.jpg` (call list), `02-playback.jpg` (player), `03-transcript.jpg` (transcript), `04-settings.jpg` (settings).

Take them at about 1080×2400 with seed data only, never real numbers or contacts. To fill a debug build with sample calls (this wipes its recordings database):

```bash
adb shell am start -n dev.lyo.callrec.debug/dev.lyo.callrec.debug.SeedDataActivity
```
