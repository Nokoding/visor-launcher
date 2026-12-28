# Security

## Report a problem

Open a private security advisory on GitHub (Security tab, "Report a vulnerability"). If that is not available, open an issue that says only that you have a security report, without the details. Please do not post exploit details in a public issue.

## What to know before you use it

- **The network.** Visor has the INTERNET permission. What it connects to is listed in the [README](README.md#privacy). There is no account, no analytics and no server of ours.
- **The phone link** listens on your home network and answers only private addresses. Pairing needs the code the TV shows. Notes, song titles and packs travel as plain HTTP, so someone on the same network could read them, including the token that identifies a paired phone. Mouse and keyboard traffic and the ADB terminal are encrypted. Never expose the port to the internet.
- **A paired phone you allow** can control the TV and run setup commands. Allow only phones you trust, and forget lost ones under PAIRED DEVICES.
- **AirPlay and Miracast** are off until you turn them on. While on, devices on your network can find the TV.
- **ADB on the TV.** If you pair Visor with the TV's Wireless debugging, it can run commands as the shell user. Its key stays in the app's private storage.
- **The accessibility service** is optional and off until you turn it on. What it can see is listed in the [README](README.md#what-the-accessibility-service-can-see).

## Releases

Every release is signed with the project's key. Its certificate SHA-256 is `edae1fa04e6dac00154ad1b97814d9327df982284735581e1d29dfbf0903e406`. The release notes and `SHA256SUMS.txt` list the SHA-256 of every file. The iPhone and iPad file is not signed, your sideloading tool signs it with your Apple ID.
