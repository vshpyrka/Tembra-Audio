# Tembra Audio privacy policy

Effective date: 7 December 2026

Tembra Audio is a music app for tuning, playing to a metronome and recording on your phone or tablet. It is
developed by Victor Shpyrka. This privacy policy explains what the app does with information on your device. The
short version: your music, recordings and projects stay on your device. The app sends only technical information
for finding and fixing faults: a crash report when it crashes, and a small record each time a session of use begins.

## What the app does not do

- It has no account and no sign-in.
- It contains no advertising and no third-party tracking, records nothing about what you do inside the app (such as
  the screens you open or what you tap), and does not use your device's advertising ID.
- It does not ask for your name, e-mail address, contacts or location.
- We do not sell any information, and we do not use crash reports or session records for anything but finding and
  fixing faults in the app.

## What stays on your device

- **Microphone.** The app uses the microphone only when you ask it to: to hear your instrument in the tuner, and to
  record a take. The tuner analyses the sound as it arrives and does not save it. Recordings are saved as audio files
  in the app's private storage on your device.
- **Audio files you import.** When you pick a file in the system file picker, the app copies that file into its
  private storage. It cannot see any other files.
- **Projects and settings.** Your projects, recordings, imported audio and preferences are stored only in the app's
  private storage on your device.
- **Notifications.** If you allow notifications, the app shows one while the metronome or a project is playing, so
  you can stop playback from outside the app.

## Crash reports and session records

When the app crashes, it saves a crash report and sends it the next time you open the app. Reports go to Firebase
Crashlytics, a Google service that processes them on our behalf (https://firebase.google.com/support/privacy). A
report contains:

- the technical record of the crash: where in the app's code it happened, and the app's state at that moment;
- information about the device: its model, operating system version, CPU type, memory, free storage and whether it is
  rooted or jailbroken;
- the app's version;
- two random identifiers created for this installation of the app (a Crashlytics installation identifier and a
  Firebase installation identifier), which let us count how many installations a crash affects. They are not your
  device's advertising ID and do not tell us who you are.

A session begins when you open the app, and again when you return to it after more than half an hour away. Each
time, the app sends a small session record to the same service: when the session began, the app's name and version,
the operating system and its version, the device's manufacturer and model, on Android the type of network connection
(for example Wi-Fi or mobile data), a random session identifier and the Firebase installation identifier described
above. Crashlytics uses these records for its crash and performance statistics about the app.

Crash reports and session records do not include your audio, recordings or projects. Only the versions of the app
distributed to testers and users send them. To send them, the Android app requests Android's internet permission.

## Retention and deletion

Crashlytics keeps crash reports and their identifiers for 90 days, after which Google starts deleting them from its
systems. Google's Firebase documentation gives no separate retention period for session records. Everything else
the app stores stays on your device for as long as you keep it there. You can delete a project in the app, delete all
of the app's data by clearing its storage in your device settings, or remove everything by uninstalling the app. We
hold no copy of that data.

## Security

Your data is kept in the app's private storage, which Android protects from other apps. Crash reports and session
records are the only data the app sends, and they are encrypted in transit (HTTPS).

## Services provided by Google

- **Device backup.** If you have turned on backup on your Android device, Android may include the app's data in your
  device's backup to your Google account. That backup is provided by Google under Google's terms, and we have no
  access to it.
- **Google Play.** When you install the app from Google Play, Google processes information about the installation
  under the Google Privacy Policy (https://policies.google.com/privacy). Google may give us aggregated statistics and
  crash reports from users who have chosen to share usage and diagnostics data with Google. These reports do not
  identify you to us.

## Children

The app does not ask anyone, including children, for personal information. Crash reports and session records contain
only the technical information described above.

## Changes to this policy

If the app ever starts handling information differently, we will update this policy before that version is
released and change the effective date above. Earlier versions remain in this file's history.

## Contact

Questions about this policy or your privacy: Victor Shpyrka, victor.shpyrka@gmail.com.
