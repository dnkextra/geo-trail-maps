# Privacy policy

Geo Trail Maps — effective 30 November 2026

Geo Trail Maps has no accounts, analytics, advertising or crash reporting. The developer does not receive any data from the app.

## Location

The app uses your device's location to show where you are on a map when you record, to build a track, while navigating, to find you a new way when you leave it and tell you when you reach a stop, and while alerts are on, to tell you when you reach or leave the places you chose. Recording, navigation and alerts continue in the background until you pause or stop them (alerts can be turned off, or set to work only while recording or navigating) or no alert is left to check, with a notification shown if notifications are allowed for the app. If the phone's motion sensor is available, the app may use it while navigating, or while alerts are on, to notice when you start moving, so GPS can be used less. Location is processed on your device and is never sent to the developer. Recorded tracks are stored like your other data (see below), so Android backup, *Back up to a folder* and files you export can include them. With each recorded track the app also keeps every position GPS reported while it recorded, including those left out of the track, with their accuracy, speed and bearing. They're stored the same way, so Android backup (as far as there's room), *Back up to a folder* and a track's *Raw GPS* download can include them too. After you delete the track, they're removed the next time you start recording, once the track has recorded nothing for a day.

## Data stored on your device

Imported maps, recorded tracks, features you add, the route you're navigating and your progress along it, alerts, and whether you were last at each alert's place, lists of the last 50 events while navigating (until you stop or replace the route) and the last 50 for alerts, with their times and places, and settings are stored in the app's private storage on your phone. They stay there until you delete them in the app or uninstall it.

Nothing from the app goes into Android's cloud backup (usually your Google account) unless you turn on *Android cloud backup* in Settings (it's off by default) and backup is on in your phone's settings. If device-to-device transfer is used, Android copies this data straight to a new phone either way. The Google backup leaves out map files and the route you're navigating, and includes raw GPS positions only as far as its size limit allows, newest first. Copying straight to a new phone includes map files too.

If you turn on *Back up to a folder* in Settings (it's off until you choose a folder), the features you add, recorded tracks with their raw GPS positions (once each track is stopped), alerts (with whether you were last at each one's place), each map's name and placement, and settings are copied to that folder whenever they change. Anyone or any app that can read the folder, including an app that syncs it elsewhere, can read them. Map files, the route you're navigating and recent events aren't copied. Files of maps and tracks you delete are deleted from the folder too. Turning it off stops the copying and leaves the files in the folder.

## Background map tiles

When a background map is shown and the phone is online, the app downloads map tiles directly from the selected provider:

- OpenStreetMap: `tile.openstreetmap.org`, operated by the OpenStreetMap Foundation ([privacy policy](https://osmfoundation.org/wiki/Privacy_Policy))
- Satellite: `tiles.maps.eox.at`, operated by EOX IT Services GmbH
- A map source you added in Settings: the server in the tile address you entered

Each request reveals your IP address and the area of the map you are viewing. When the map follows your position, that area is near where you are. The provider's own privacy policy applies to these requests. Downloaded tiles are cached on your device.

Each map has its own background map. A map you open for the first time uses the default set under "Background map for new maps" in Settings, which is OpenStreetMap on a new install. If you updated from an earlier version, the default is the background you chose last. To stop tile requests, set that default to None, and set the background map to None under Layers on any map that already shows one.

## Exporting and sharing

When you export or share features, tracks or maps, the app hands the file to the app or location you choose. What happens to it after that is up to you and that app.

## Contact

Questions about this policy can be raised at https://github.com/dnkextra/geo-trail-maps/issues.

## Changes

Changes to this policy are published in this file, and its history is available in the repository.
