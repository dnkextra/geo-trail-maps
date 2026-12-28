# Geo Trail Maps

An offline Android map viewer for geospatial PDFs, with GPS, track recording and trail distances.

## What it does

An offline Android map viewer for geospatial PDFs, often called GeoPDFs. It opens the PDF maps that Avenza Maps imports and exports.

Maps, GPS and tracks work with no connection. The optional background map (OpenStreetMap on a new install) loads its images online. Set *Background map for new maps* to None in Settings to keep everything offline.

- **My Maps**: import geospatial PDFs (several at once) with the file picker, or open one from another app with "Open with" / "Share". Each map shows a thumbnail and how far you are from it. Put maps in folders, and sort by name, distance or date added. *Archive* (in a map's menu) moves a map to the *Archived* section at the bottom of the list, and *Unarchive* brings it back. *Export PDF* (in a map's menu, or the map view's menu) saves the original PDF again, in case you've lost it.
- **Map view**: pan, pinch zoom, two-finger turning (snapping to north when let go near it), fling, double-tap zoom, double-tap-and-drag zoom and two-finger tap to zoom out, with sharp re-rendering as you zoom in. Shows a GPS dot with an accuracy circle and compass heading (grey when the GPS fix is old), a coordinate readout (tap it to copy your coordinates, always as decimal degrees) and a scale bar. Tap the locate button once to follow your position, and again for compass mode, where the map turns with you. Compass mode stays on while you search, zoom to things or use the tools (it holds still while you place or tap out points, and frames things with room to turn); panning or turning the map by hand leaves it, keeping the map as turned. Whenever the map isn't north up a compass shows: tap it for north up. Far from the map, where its projection leans or is even upside down, the view turns to keep north up where you're looking. A pinch that starts as a zoom never turns the map until your fingers lift. While following you, zooming keeps you in the middle of the screen. Past the map's edge everything carries on over the background map: following, compass mode, panning and zooming, Navigate, Find route, drawing and recording. Tracks and layers shown on all maps appear on each map they reach or come near (within half the map's longer side, but at least 2 km and at most 25 km; always 25 km for an off-map area), and carry on past its edge; anything farther away doesn't show there. Every map zooms in to about 20 m across the screen, or further if it covers a small area; past a point the page itself is enlarged rather than redrawn sharper (less far on maps hundreds of kilometres across, or far from the map). The view can go up to about 1,500 km from the map by hand, where its georeferencing stops making sense; the locate button goes to you however far away you are, and from there you can pan on. If you're standing on a different imported map, the app offers to open it.
- **Off map**: somewhere no map covers? The globe button in My Maps opens the background map alone, around where you are, with GPS, tracks, Navigate and the + tools. When the first point, line, area, trail, import or track is added, it's saved in My Maps as an *Off-map area* named for the day (rename it there like any map), so you can come back to it. Its area starts small and grows to take in what's added and the tracks recorded on it. Whatever shows on all maps appears within 25 km of it. *Zoom to features* (in its menu) stands in for *Zoom to whole map*. It uses *Background map for new maps* like any map: with that set to None it shows nothing but your position and what you add, until you choose a background map in Layers. When you're on a map, the app offers it; it offers an off-map area only when no map covers where you are.
- **Track recording**: record a track that keeps going with the screen off, pause and resume it, and see distance, time and ascent. While it records, the *Track* button's icon sits on a filled pill and its label reads *Recording*; while paused, the pill is only outlined and the label reads *Paused*. *Navigate* does the same while navigating (*Navigating*), and reads *Arrived*, outlined, once you've arrived. Moving while paused, or continuing a track somewhere else, starts a new segment: the gap isn't counted or drawn, and GPX export writes each segment as its own `trkseg`. Tracks recorded in the app currently belong to no one map: each is added to a *Recorded tracks* layer as soon as it starts, shows on every map it reaches or comes near, keeps each point's time and elevation (exported to GPX), and can be continued later. A track being recorded is a track like any other: it's listed with the others (marked *Recording* or *Paused*), and can be renamed, recoloured, hidden or deleted while it records. Tapping a track, or the recording bar, opens its sheet: distance, time and ascent, pause and stop while it records, download, continue, and the maps it crosses to view it on. Stop asks once, and offers to name a new track; a track stopped before it has any points is removed. Starting or continuing a track while another is recording or paused asks before stopping that one. Recording can be paused or stopped from any map, from *Tracks* in My Maps (which lists every track and everything else shown on all maps, including any no map shows, each with its own show/hide box and menu), or from its notification. Resuming far from where a track was paused asks first. An unfinished track is recovered if the app is closed. Every GPS position reported while a track records is also kept with it, including those left out of the track for poor accuracy or for being under 5 m from the last point, with their accuracy, speed and bearing, so tracks can later be smoothed from all of them; a track's download offers this as *Raw GPS* (CSV).
- **Long press** on the map marks the spot with a crosshair and offers *Copy* (its coordinates), *Find route* (from where you are) and *Add point*.
- **Navigate**: tap the map or a point to add numbered stops at the end of a route through them, with its total distance (and a reminder that more taps add more stops). Stops are always numbered in order (1, 2, …), and each keeps its colour on the map and in the list however they're reordered, so you can see which one moved; the last one has a flag. In the list, a stop on a point shows the point's name, and any other its coordinates. Tap the stop strip to open the list, drag stops to reorder them (the new route is shown dashed over the old one while you drag), ✕ to remove one, or long-press a pin on the map and drag it. *Undo* undoes any change. *From me* (on if GPS says you're on the map) starts it where you are, shown by the blue location dot; otherwise it starts at your first stop. *Trails* (on by default) follows trails, going straight where there are none; turned off, the route is straight lines. *Save* saves it, with a name, into a *Saved routes* layer, shown on every map they reach or come near, and *Start* starts navigating it. *Find route*, from a point's sheet or a long press, opens the same with the point as the destination: stops you tap go before it until you move or remove it. *Navigate* on a line or track's sheet opens the same panel with a stop at each end, and that leg keeps the line's exact shape: a stop placed on the line splits it, and both halves keep the shape.
- **Navigation**: put your phone in your pocket and walk. Like a satnav, it always guides you from where you are to your next stop: if you're not on the route (including when you start somewhere else, or skip a stop), it finds a new way there, along trails, and buzzes three times if you'd been on the route and left it. The buzzes say what to do: one (a stop reached, or GPS back) needs nothing, two short (a proximity alert) means look at your phone, and three long (a new way, or GPS lost) means check the map. Arriving at the last stop has its own rhythm: two short, then one long. You can try them in *Settings*. The first few times you start, a message lists them; *Got it* stops it, and any message on the map can be swiped away. The map shows the route ahead, greys out the stops you've reached, and shows how far is left. Tapping its status row closes any tool that was open (such as *+*; trails drawn but not added are asked about first, then tap it again) and opens a sheet in place of the row and the bottom panel (under the recording bar, if a track is recording), with the next stop, how far to it and how far is left, Pause, mute and Stop, and the stops: those reached in grey, then you, then those ahead, which you can drag to reorder or remove (with undo; removing the last one asks to stop). While the sheet is open, you can also long-press a stop's pin on the map and drag it, as when planning. *+ Add stop* turns the bottom panel into one for adding a stop: tap the map or a pin, and the stop goes where it adds the least distance to the way ahead (along trails, if the route follows them). The sheet then opens again with the new stop tinted and marked *New* (and its pin enlarged on the map) until the sheet closes, so you can drag it elsewhere if that's not where you want it. *Undo* takes it off; ✕ goes back without adding one. The sheet also lists what has happened, such as new ways and stops reached. A straight part of a route counts as followed within a widening margin far from its end, so it guides you without rerouting as you wander. Its status row, with Pause and Stop, is also on My Maps and Tracks. Navigation works with the screen off, on any map and along with track recording, and lasts until you stop it. You can pause it, so it doesn't buzz or use GPS, and resume it in the app. *Save* there does the same as before Start, with the way as it is now. If the phone restarts, it carries on when you next open the app. To save battery, GPS checks less often when you're far from the end of a long straight part, or haven't moved for a while, and stops once you've arrived. It never slows down while recording.
- **Search / go to**: type coordinates in any supported format, part of a feature's name or notes, or text printed on the map, such as a road name (Android 15, or 13–14 with system updates; not on scanned maps, or where lettering is drawn as shapes).
- **Adding points, lines and areas**: tap *+*. *Point* places a pin with the crosshair, which starts at your position; *Line* and *Area* are drawn by tapping points, with their length or area shown as you go. Each has a name (as you type it, the names of features you already have, imported ones included, are offered, the most common first), notes and a colour (lines and areas also an opacity, 50% unless changed), and you can copy a point's coordinates. *Show on* in its sheet says where it shows, and changes it with a tap: *All maps* (every map it's on or near) or *This map only*. New ones start with *All maps*; if you change it while adding one, the next ones start with your choice. Changing it later changes only that feature. One added too far from the map to show there from all maps is kept with this map. A point can also have an icon: any emoji, shown in its pin. The icons you've used most recently are a tap away in its sheet, and KML export keeps them. Lines, areas and tracks can have an icon too, shown in lists but not on the map. They're listed under *Layers*, as *My features on all maps* and *My features on this map*, where each layer's line shows the icons in it with their counts: tap one to show or hide everything in that layer with that icon (each feature's own checkbox follows). When they don't all fit, the rest are under the line once the layer is open.
- **Trail distance**: *Navigate* with *Trails* on measures the walk between the stops along trails, taking the shortest way. The trails are the lines in the PDF's own layers named like trails, paths or roads, imported layers you turn on with the hiking button under *Layers* (choosing which KML folders count), single lines with *Use as trail* in their sheet, and trails you add. Lines are joined where they cross or end within 10 m of each other; parts with no trail are measured straight and shown dashed.
- **Proximity alerts**: *Add alert* in a feature's sheet buzzes when you arrive, leave, or both: within a distance of a point (100 m unless changed), on a line or track, or inside an area. An alert works once, every time, or until a date and time. If you're already there, arriving waits until you've left and come back. *Proximity alerts*, in the map view's menu, has a switch for the alerts on features kept with that map, one for each alert, a link to the alert settings for all maps, and which went off recently. Alerts work whichever map is open, even if their layer is hidden, unless that map's alerts are switched off. Features with alerts show a bell, and a point's radius shows while you edit it. The bell on My Maps lists every map's alerts, grouped by map. They aren't exported. GPS is used less when you're far from all of them or haven't moved for a while. If it can't find you, each check gives up and tries again later. In *Settings*, all alerts are *Always on*, *While recording or navigating* (to save battery), or *Off*, and it explains what affects battery use. Whether to vibrate, play a sound, and buzz on silent are set once, for alerts and navigation alike.
- **Route limits**: the app doesn't account for real-world conditions or safety. Not feeling a buzz doesn't guarantee you're on the route. Routes are based on map lines and may not be optimal or traversable. Trail maps may be inaccurate, so distance estimates may also be inaccurate. The app says so the first time you use Navigate, and under *Settings*.
- **Adding trails**: *Layers → Add trails*. *Draw* a trail by tapping points (they snap onto trails nearby, so junctions connect), then *Next trail* for the next one. *Pick from map* takes lines printed in the PDF: lines that can be picked have a faint tint; tap them to select, or select every line drawn the same way at once. Undo steps back through points and selections. Nothing is added until you *Confirm*; closing with trails pending asks whether to add or discard them. Added trails go into the "My trails" and "From the map" layers, which aren't drawn on the map unless you tick them.
- **Import**: add GPX, KML or KMZ files: waypoints, tracks, routes, paths and polygons. Each file becomes a layer under *Layers* (a GPX track or KML placemark in several parts stays one track, with gaps between the parts), hidden at first so it doesn't cover the map, and you can show, rename or delete a whole layer or anything in it. *Show on all maps* makes what's in a layer appear on every map it reaches or comes near, instead of just this one.
- **Export**: *Download features…* in the map view's menu (or *Download…* in the menu of any one feature, under *Layers* or in *Tracks*, or in a track's sheet) lets you name the file, pick KML (each imported layer becomes a folder) or GPX (or, for a track recorded in the app, its *Raw GPS* positions as CSV), and choose which features to include, by layer or one by one. For a whole map, tracks and other features shown on all maps are listed when they're nearby, but only those that reach the map start ticked. The file goes straight to Downloads, and the message that confirms it has a *Share* button for sending it somewhere else.
- **Backup to a folder**: off until turned on under *Settings → Backup*, which asks for a folder; turning it off stops it and leaves the files. From then on the features, tracks, raw GPS of stopped tracks, alerts, each map's details and settings are copied into a *Geo_Trail_Maps_backup* folder there a few seconds after they change, and when you leave the app, named after them so other apps can open them: `Tracks/<date>_<track>.gpx` with `<date>_<track>_raw_GPS.csv` (the date it was recorded, e.g. `2026-12-11_Lake_loop.gpx`; spaces become `_`), `Maps/<map>.kml`, `All_maps.kml`, and `library.json` for maps' details, alerts and settings (a README describes them). Map and track names are kept unique for this (a repeat gets " 2"). Only changed files are written; a map or track renamed or deleted in the app is renamed or deleted there too. It's one-way: the app never reads it back. Map files aren't included. Choosing a folder another app syncs (e.g. Syncthing) keeps a copy off the phone. Settings shows when it last worked, and a message says if it starts failing.
- **Android's backup**: off unless *Settings → Backup → Android cloud backup* is on (for privacy; moving straight to a new phone works either way). The app chooses what goes into Android's backup, which holds 25 MB per app and otherwise skips an app over that without a word. Settings, alerts, maps' details and thumbnails, features and tracks always go in; then raw GPS, newest track first, while there's room. Map files are left out, except when moving straight to a new phone. After a restore, a map without its file is marked *Map file missing* in My Maps: it opens with your features over the background map, and *Put back map file…* in its menu takes the original PDF (one whose page is a different size is refused).
- **Background map**: OpenStreetMap or satellite tiles, or tiles from a source you add in Settings (an `https://…/{z}/{x}/{y}` address), drawn under and around the PDF, so you can see what's beyond the map's edges. Tiles you've viewed are cached and may show offline; areas or zoom levels not viewed online won't. Each map remembers its own choice (or none) under *Layers → Background map*.
- **Settings**: everything that applies to all maps, in sections. Choices show what's selected, and open to change it. Choose the coordinate format (decimal, DMS, DDM, UTM) and metric or imperial units. Choose the GPS accuracy a track point needs to be recorded: 35 m or better (the default), 100 m or better, or any accuracy. Choose how close counts as being on the route you're navigating (25 m unless changed), what buzzes, and whether each buzz also plays a sound (off unless changed, and never on silent, vibrate or Do Not Disturb). Turn off *Reopen the last map* to always start on My Maps; when it's on (the default), the app starts on the map you left open if you're on it or within 2 km of it.

Requires Android 13 (API 33) or later. Doesn't need Google Play Services. The only feature that uses the network is the optional background map.

## Build

```
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # parser / geo / export tests
adb install app/build/outputs/apk/debug/app-debug.apk
```

The release build (`assembleRelease`) is minified to about 2.4 MB and signed with the release key (see below).

## Releases and signing

Release APKs are attached to GitHub releases (`vX.Y.Z`). To cut one, bump `versionCode` and `versionName` in `app/build.gradle.kts`, then:

```sh
./gradlew assembleRelease
cp app/build/outputs/apk/release/app-release.apk geo-trail-maps-<version>.apk
apksigner verify --print-certs geo-trail-maps-<version>.apk | grep SHA-256
# must be 857b0ecd5204161181ca9d74a70e19175dee31e0057dbab6614523ae3bd8f13a
zip -r geo-trail-maps-<version>-licenses.zip LICENSE THIRD_PARTY_NOTICES.md licenses/
gh release create v<version> geo-trail-maps-<version>.apk geo-trail-maps-<version>-licenses.zip --title v<version> --notes "..."
```

The signing material lives outside the repo:

```
~/sandbox/.signing/geo-trail-maps/
├── release.keystore    # RSA 4096, valid to 2056, alias "geotrailmaps"
├── credentials.env     # KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD
└── certificate.txt     # fingerprints, for checking an APK against the key
```

The build looks first for a copy of `release.keystore` and `credentials.env` in the project root, then in that folder. Both are gitignored. To use another location, pass `-PgeoTrailMaps.signingDir=...` or set `GEO_TRAIL_MAPS_SIGNING_DIR`.

**Keep a backup of that folder, and update it whenever the key or credentials change.** Android identifies an app by its signing key. If you lose the key, no future build can install over an existing one, and the only fix is to uninstall and reinstall, which deletes all imported maps and features.

If the build can't find the key, `assembleRelease` fails at `preReleaseBuild`. An APK signed with any other key can't update an existing install (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`), so check the certificate fingerprint above before publishing. Debug builds don't need the key.

## Code layout

The terms used in the app and the code (Map, Feature, Track, Trail, Route, Layer, …) are defined in [GLOSSARY.md](GLOSSARY.md).

```
app/src/main/java/org/geotrailmaps/
  pdf/PdfFile.kt            minimal PDF object reader (xref tables/streams, object streams, Flate)
  geo/GeoPdfParser.kt       reads georeferencing: ISO 32000 /VP+/Measure and OGC /LGIDict
  geo/GeoReference.kt       page <-> lat/lon transform, neatline, distance from map
  geo/GeoMath.kt            homography fit, local transverse Mercator, UTM, geodesy
  geo/TrailNetwork.kt       trails joined where they meet; shortest routes along them
  geo/PdfLayerLines.kt      stroked lines in the PDF, with how they're drawn, or of named layers (e.g. "Trails")
  ui/map/MapLines.kt        the PDF's lines that can be picked as trails
  render/PdfPageRenderer.kt Android PdfRenderer wrapper (renders page regions)
  render/BasemapTiles.kt    Background map sources, tile fetching and caching (memory + disk)
  data/                     map library storage, features + layers, settings, formatting
  data/FeatureImport.kt     GPX / KML / KMZ import;  data/FeatureExport.kt  KML / GPX export
  data/FolderBackup.kt      one-way backup to a folder the user picks
  data/AppBackupAgent.kt    what goes into Android's backup, to fit its 25 MB
  data/CoordinateParser.kt  typed coordinates (decimal, DMS, DDM, UTM)
  track/                    track recorder + foreground location service
  track/RawPositions.kt     every GPS position while a track records, kept or not (CSV per track)
  location/                 GPS + compass (platform LocationManager)
  ui/theme/Theme.kt         <- app colours (AppTheme) and map overlay styling (MapStyle)
  ui/MapListScreen.kt       "My Maps"
  ui/map/MapScreen.kt       map screen layout: top bar, status line, toolbar, panels
  ui/map/MapView.kt         pan/zoom canvas
  ui/map/MapOverlay.kt      drawing of location, pins, lines, measurement
  ui/map/FeatureSheets.kt   feature sheets and feature list
```

To restyle the app, start with `ui/theme/Theme.kt`. Screen layouts are plain Compose in `ui/`.

## How georeferencing works

The parser reads the control points from the PDF: GPTS lat/lon paired with LPTS page positions. It flattens lat/lon, then fits a projective transform to the page. Maps whose coordinate system is Mercator (as web maps use) or plain lat/lon are flattened the same way; all others with a transverse Mercator projection centred on the map. This means no projection database (PROJ/GDAL) is needed. In a test, a 60 km UTM map georeferenced only by its corners came out within 5 m, and Mercator and lat/lon maps are placed exactly if the file names their coordinate system. Continent-wide Albers projections are the weak spot: at middle latitudes about 4 m off on a 20 km map and 15 m on a 40 km one.

## Limitations

- `.avenzamap` files are Avenza's encrypted, proprietary format and can't be opened. Ask the sender for a geospatial PDF of the map.
- GeoTIFF, multi-page PDFs (only page 1 is used; import says so) and password-protected PDFs aren't supported.
- Datum shifts are ignored: NAD83 and WGS84 are treated as the same. Old NAD27 maps can be off by tens of metres; import and *Map info* warn when the coordinate system names such a datum.
- There's no restore from *Backup to a folder* inside the app: it's one-way. Neither it nor Android's backup includes map files (except moving straight to a new phone): keep the original PDFs.

## License

Original project code, documentation, and artwork are available under the
[MIT License](LICENSE), including for commercial use. Third-party components,
test maps, and online map services retain their own terms; see
[Third-party notices](THIRD_PARTY_NOTICES.md).

The APK bundles `LICENSE`, `THIRD_PARTY_NOTICES.md`, and the Apache License text,
shown under Settings → Open-source licenses. When distributing an APK, also
include them and the `licenses/` directory in the accompanying distribution
materials. Keep the on-map provider credits visible. Review the notices when
changing dependencies or map providers; release builds fail if a runtime
dependency isn't covered (`./gradlew checkLegalNotices`).
