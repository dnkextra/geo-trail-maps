# Live Routes and Alerts

This is the agreed design. It's built on the branch `live-routes-and-alerts`, but hasn't been tried on a phone yet.

It was then simplified to work like a satnav: a Live Route always guides you from where you are to the next Stop, and finds a new way when you leave it. That replaced the way back, the way to the route, changed course and direction, and the separate Measure tool. There are only a few buzzes, and fewer settings.

## Why

You plan a Route, then walk it from memory with your phone in your pocket. The phone buzzes when it finds you a new way (you've left the Route) and when you reach a Stop, so you only need to take it out when you feel lost. It has to work well on real walks without using much more battery than recording does today.

## Navigate

- **Toolbar:** Add · Navigate · Track · Layers. Measure is gone: Navigate does all it did, as it can always save its route.
- **Navigation panel:** it fits the usual 112 dp bottom panel. The first row has two chips, **From me** and **Trails**, then Undo and Close; the second has the route's whole distance, the stop strip, Save and Start. Start is the only filled button: a chip that's on is tinted, with a ✓ and a darker outline.
    - **Stops:** each tap on the map adds a Stop at the end, on a Point if it was tapped (with its name), else on the nearest Trail if one is close, else right there. Stops are numbered by their place in the order (1, 2, …), so the numbers change when they're reordered. Each also gets a colour that stays with it (from an internal letter, never used again in that route), the same on its pin, in the strip and in the list, so a reorder shows which Stop went where. Pins are teardrops like a Point's, with the number where a Point has its dot. The last has a ⚑. In the list, a Stop on a Point shows its name, any other its coordinates (in the chosen format). After the first Stop, the panel keeps a small "Tap the map to add stops" above the distance and stop strip. With From me, while only your position has moved, the distance and route found from where you were stay shown until the new one is found, so they don't flicker. Where you are is always the blue location dot.
    - **The list** opens right above the panel from the strip, under the status row or recording bar; the panel stays put. Stops are dragged to reorder them (by the handle, or a long press on the row), and ✕ removes one. While dragging, the new route is drawn dashed over the old one, faded. A pin can also be long-pressed and dragged on the map. Undo undoes any change. There are no distances per leg.
    - **From me** starts the route where you are, and moves with you until you press Start. Without it, the route starts at Stop 1. It's on if, when Navigate opens, there's a recent GPS position on this Map. After that, only the user changes it. Find route turns it on whenever there's a recent position, on the Map or off it. Navigating always goes from where you are anyway: this is only about what's drawn and measured, and whether Stop 1 is where you start.
    - **Trails** (on by default) follows Trails, straight where there are none, and offers Add trails when the Map has none. Off, the route is straight lines, and so is any new way found for it.
    - **Save** and **Start** are always both there. Save asks for a name ("Route" and the date and time to start with) and saves into Saved routes, as it does after Start.
- **Find route** (on a Point or a long press) opens the same panel with the destination filled in. Stops you tap go before it, until it's moved or removed. (Otherwise new Stops always go at the end: putting them where they add least distance breaks on loops.)
- **Navigating a Line or Track:** **Navigate** on its sheet opens the navigation panel with a Stop at each end, from the end nearer you, and from then on it's like any route you tapped yourself. The leg between them keeps the Line's exact shape. Reversing keeps it. A Stop put on the line (within 25 m) splits it, and both halves keep the shape; moving that Stop away or removing it joins them again. Reordering or removing one of the line's ends makes that leg an ordinary one. Trails only affects ordinary legs. A new way while navigating only takes you back to the line (see Rerouting).
- **Wording:** the thing is a **Live Route** and the action is **Navigate**. The navigation panel's button is "Start" and the ending action is "Stop navigating". Notifications say things like "Rerouted", "Reached stop 2" and "Navigating · 2.3 km left".

## Live Route

A Live Route is the way from where it was last found through each Stop still ahead, with how far along it you are and which Stops you've reached. Like a satnav's, it's replaced whenever you leave it and whenever its Stops change.

- **One at a time:** it's a copy, so editing or deleting the original Line, Trails or Map doesn't affect it. It keeps going off the Map or while another Map is open, and shows on every Map it crosses. Recording is separate.
- **Starting:** it starts off the route until a Position says otherwise, so starting away from it (from home, or with From me off) finds a way from you to Stop 1 at the first Position. If you're already at Stop 1, it counts as reached, without a buzz.
- **Progress** only goes forward, up to the next Stop, as getting past a Stop without reaching it would skip it. Of the places on the route close enough, it's the one closest to your progress, so where the route crosses or overlaps itself it keeps to the part you're on. It's drawn only ahead of you.
- **Leaving:** you're off after 10 s beyond the margin (25 m by default, 10 to 100 m in Settings, or the GPS accuracy if that's worse), or 10 s behind your progress by more than the margin plus 4 times the accuracy (GPS drifts that far while you stand still). That's turning back, skipping a Stop, or taking another way.
- **Straight parts** count as followed within a margin that widens away from their end, by a fifth of the distance to it (about 11°). So a straight way to a far Stop is a heading: wandering from it doesn't reroute every few minutes, and driving to a route's start from home doesn't either. Near the end it's the usual margin.
- **Rerouting:** as soon as you're off, it finds a way from your last Position to the next Stop, along Trails (straight lines if there are none, or for a route without Trails). Those are the Trails of the last Map opened while navigating, unless those of another Map opened before make a clearly better way, alone or changing from one Map's to another's. So looking at another Map on the way, far off or of a later part of the route, doesn't lose the Trails around you. It uses that way only as far as where it first gets back to the route before the next Stop, and the route from there, so a Line or Track keeps its shape. Where the route passes there more than once, it's the next pass ahead (or one up to 100 m behind). It runs in the background, with the screen off. After leaving the route, even right at the start, it says "Rerouted" and buzzes three times. Starting away from the route instead says "Route to stop 1" (or the next Stop), without a buzz.
- **Skipping a Stop:** it's still the next one, so you're routed back to it until you remove it.
- **Stops:** listed in the navigation sheet: those reached in grey, then you, then those ahead. Each one ahead can be dragged to a new place in the list, or (while the sheet is open) its pin long-pressed and dragged on the map, or removed, which finds a new way from where you are through them (keeping the way to the next Stop if it hasn't changed). **+ Add stop** puts away the sheet and turns the bottom panel into one for adding a Stop: "Tap the map or a pin" and ✕, with "It goes where it adds the least distance. You can move it after." A tap adds the Stop where it adds the least distance (along Trails if the route follows them, else straight) to the way from where you are through the Stops ahead (possibly before the next one, or after the last), then the sheet opens again with the new Stop's row tinted and marked **New**, scrolled into view, and its pin drawn bigger with a halo, until the sheet closes or another is added. Drag it in the list or on the map to put it elsewhere. ✕ (or Back) returns to the sheet without adding one. **Undo** undoes the last change. Removing the last Stop left asks to stop navigating instead.
- **Reaching a Stop:** being within the margin (at most 25 m), or the GPS accuracy, of it. It buzzes once. Reaching the last one is arriving: that gives the Arrived buzz (two short, one long), shows Arrived, needs no more GPS, and only Stop is left to do.
- **Mute this route:** the speaker button in the navigation sheet, off for each new route. It stops all the Live Route's buzzes and sounds, including GPS lost. Alerts still buzz.
- **Pausing:** Pause is in the status row (when no Track is there too), the navigation sheet, and the notification. A paused route's notification has Resume. While paused, there are no buzzes, progress doesn't change, and the route doesn't use GPS. It stays paused after a restart. Resuming is like a break in GPS: if you're off the route, it's found again.
- **Ending:** **Stop always asks and offers Save and stop**, which asks for a name and saves the current way. Save is also in the navigation sheet. The notification's **Stop navigating** button opens the app to ask.
- **Status row:** there's one row, which splits in half when you're also recording. It's on My Maps and Tracks & features as well as the map, so you can see and control recording and navigation without opening a map; there, Navigation opens its navigation sheet without the map. On the map, it (or the recording bar) is always above the bottom panel, and above the stop list when that's open. The navigation sheet takes its place; a track being recorded then shows as the small chip above the scale bar, as in full screen. When either runs alone, it has Pause and Stop (only Stop once arrived); with both, the route's are in the navigation sheet and the Track's in its own. It shows the distance left: along the route, or while off it, straight to the next Stop and on from there, with "~".
- **Recent** in the navigation sheet lists new ways, Stops reached, arriving and GPS lost or back, newest first, as before.
- **While one is running:** Navigate on the toolbar opens its navigation sheet. Starting another asks before replacing it.

## Approved in the mocks

- **Colours:** the planned Route and the Live Route are blue. The Live Route's part of the status row turns orange when you're off the Route.
- **Toolbar with large text:** the buttons have equal widths, and their labels stop growing when they run out of room. While recording or navigating, Track and Navigate open their details, and their icon sits on a filled pill (in the app's primary-container colour) with the label *Recording* or *Navigating*; while paused, the pill is only outlined and the label reads *Paused* (or *Arrived* once navigation has arrived).
- **Split status row with large text:** each half drops its icon and shows only its main number, such as "Off route / 360 m".
- **No Trails:** Start still works, with **Add trails** beside it.

## Alerts

- **Setup:** each Point, Line, Track or Area can have one Alert. Choose Arrive, Leave or Both, then **Once, Always or Until a date and time**. The default is Arrive, Once. Points use a distance of 100 m by default, Lines and Tracks use the margin, and Areas use their edge.
- **Firing:** Arrive fires at the edge or distance, and Leave fires a full margin beyond it. Each needs 10 s. A repeating Alert can't fire again until you've crossed back. A Once Alert turns off after firing. An Until Alert fires every time, then turns off when its time is up. You can turn either back on.
- **If you're already there:** Arrive waits until you've left and come back, but Leave can fire the first time you go. This applies when an Alert or the Alerts switch is turned on, and after the Feature or its Alert is edited.
- **On the map:** each Feature with an Alert has a small bell, beside a point's pin or at the middle of a line or area. While a point's Alert is edited, the map centres on it and shows how close counts as there.
- **Where they work:** Alerts in a Global layer work everywhere. Alerts in a Map layer work whichever Map is open, unless that Map's Alerts are switched off; each Alert remembers its Map (one saved before that was kept learns it when its Map is next opened). Hiding a Layer doesn't silence its Alerts. Alerts aren't exported, and deleting a Feature deletes its Alert.
- **All of them:** the bell on My Maps lists every Map's Alerts, grouped by Map, with Everywhere first. Each can be turned on or off or edited there.
- **When they work:** one setting for all Alerts, in Settings: **Always on**, **While recording or navigating** or **Off** (the default). While recording or navigating, Alerts never use GPS by themselves. Paused Tracks and Live Routes don't count. Each time recording or navigating starts again after neither was running, Alerts start again, so being there already doesn't fire. Switching from one to the other without a break doesn't restart them.
- **Battery notice:** the first time an Alert with no end time is saved (Once or Always, unless Alerts only work while recording or navigating), a dialog explains what affects battery use and how to use less. Its buttons choose **Always on** or **While recording or navigating**, which also turns Alerts on. Without precise location, the choice is kept and set once it is allowed. **How alerts use battery** in Settings shows it again.
- **Adding one:** the Feature's sheet has "Add alert", or a summary such as "Alert: arrive · once". Both open the same editor. If the Alerts switch is off, saving asks "Turn alerts on?".
- **Names:** users see **Navigation**, not Live Route, which is only for the code and these docs. Alerts are **Proximity alerts** wherever the kind isn't clear (the menu, its screen, Settings and notifications), but just alerts on a Feature or once that's clear.
- **Try the buzzes** opens a list that says what each buzz means. Tapping one plays it.
- **What's global:** everything that applies to all maps, routes and Alerts is in Settings, in sections: General, Background maps, Recording, Proximity alerts, Navigation and proximity alerts (what they share), and About. A setting with several options shows the current one, and opens them in a dialog. Longer text opens too.
- **Alerts screen:** this is called **Proximity alerts**, as is its item in a map's menu. It opens from there, and is about that map. It has one switch for this Map's Alerts, a link to the Alerts section of Settings (which also shows whether they're on), this Map's Alerts, those that work everywhere and those kept with other Maps near it (grouped by Map, each with that Map's own switch), and an on/off switch for each. Tapping an Alert opens its editor, as its arrow shows, with a line between that and its switch. **Recent** keeps the last 50 times Alerts went off (and GPS was lost for them), with their time and place, but not Live Route events. Tapping one with a pin shows it on the map. **Clear** only clears these.
    - The switch for a Map's Alerts is "Alerts kept with" and its name wherever it's offered, My Maps' list of every Alert included. It is on by default, and doesn't change each one's own switch. It doesn't affect those that work everywhere. When it's turned back on, they start again.
    - Saving an Alert that can't go off, as all Alerts or this Map's are off, asks whether to turn them on. Its row in the Feature's sheet says which are off.
    - Going back from Settings returns to the Alerts screen, with the map as it was.
- **Navigation sheet:** on the map it takes the place of the status row and the panel below it, toolbar or tool, using their room too (off the map, as a bottom sheet). Opening it, or the track being recorded, from the status row closes any tool that was open (adding, planning, search; trails not yet added are asked about first). A Track being recorded has no bar while the sheet is open: closing it brings the row back, with the Track in it. From the top:
    1. The next Stop, how far to it, and how far is left.
    2. **Pause** (or **Resume**), mute, Undo and **Stop**.
    3. Stops reached, You, and the Stops ahead, with **+ Add stop** (on the map).
    4. **Save** and **Recent**.

## Buzzes and notifications

The buzzes say what to do when you feel one, with the phone in a pocket: nothing, look at the phone, or check the map. Arriving has its own rhythm, as it comes once a route.

| Buzz | Pattern | Means | Used for |
|---|---|---|---|
| **Note** | One buzz | Keep going | Reaching a Stop of a Live Route (not the last), GPS back |
| **Alert** | Two short buzzes | Look at your phone | Proximity alerts, arriving and leaving alike: the notification says which |
| **Check** | Three long, strong buzzes | Check the map | Leaving the route (once the new way is found), GPS lost |
| **Arrived** | Two short, then one long | Done | Arriving at the last Stop of a Live Route |

- **Starting:** the first three times, starting lists the buzzes in a message with **Got it**, which stops it for good. Messages on the map can be swiped away.

- **Several events in one batch:** Recent lists them all. Every Alert that fires posts a notification, with at most one Alert buzz per batch. The Live Route buzzes first, then there's a short gap before the Alert buzz.
- **GPS lost:** after about 5 minutes without a usable Position, a Live Route posts "Can't tell if you're on the route" and gives the Check buzz, at most once every 30 minutes. When GPS has been back for 10 s, it gives the Note buzz, but only if losing it buzzed. Alerts alone get only a notification. The times when the app turns GPS off on purpose between slow checks don't count. The check can run late while the phone sleeps, and can't warn you if the app is killed or the phone dies.
- **Buzzes in Settings**, under Navigation and proximity alerts, for both: **Vibrate**, **Play a sound**, **Also on silent / Do Not Disturb** (only while vibrating), and **Try the buzzes**. All are on by default except the sound. To silence one route, mute it. Buzzes use the alarm type on silent, which normally works then; the help text says phone settings can still block them. Sounds follow each buzz's rhythm, with a different pitch for each. They use the notification volume and never play on silent, vibrate or Do Not Disturb.
- **Notifications:** event notifications make no sound and disappear after 10 minutes. One ongoing notification lists what's running. Android allows three buttons, so they're used in this order:
    1. Pause for each of recording and navigating ("Pause track" and "Pause route" with both).
    2. Stop recording and Stop navigating, if there's room.
    3. **Alerts off**, but only if there's room. Otherwise you turn Alerts off in the app.
  A paused track or route has its own notification, with Resume and Stop. Resume opens the app, which resumes it at once, on whichever screen opens.
  These show in full on the lock screen, even where the phone hides private content. Their Pause works there; every other button needs the phone unlocked, so one can't be pressed by accident.
- **Use while locked** (a setting, off by default): while there's a track being recorded or a route being followed, paused ones included (so they can be resumed there), the app shows over the lock screen. Things can be added there, and tracks and routes paused, resumed and stopped (stopping asks), but Stops can't be moved or removed, or that undone, until the phone is unlocked, except one added in the last 30 seconds. Features work the same way. Stopping there leaves the app showing until the screen goes off. Settings, Alerts and Tracks & features don't show there: tapping the notification closes them. See `ScreenLock`.
- **Still recording or navigating?** After an hour within 150 m of one spot while a track records or a route is followed (not paused, not arrived), a notification on its own high-importance channel asks "Still recording?" (or navigating, or both), with **Pause**, **Stop** and **Continue**. Stop works as in the ongoing notification: a route's opens the app to ask. It's asked once each time you stop somewhere: swiped away, it isn't asked again until you've moved and stopped again. After Continue, not for that track or route for 12 hours. It has its own alarm, as GPS may be lost indoors, where one is most likely forgotten. Nothing is paused or stopped without asking; an arrived route needs no GPS, so isn't asked about.

## GPS and battery

One foreground service handles recording, Live Routes and Alerts. It only runs while you're recording, have a Live Route that isn't paused, or have the Alerts switch on with an Alert that could fire (only with one of the other two, if Alerts are set that way). Otherwise, GPS is only used while the map is open on a lit screen, where it works as usual.

It normally gets a Position every 2 s, delivered in batches of up to 30 s when the screen is off. Each Position has its own time, so the checks can replay a batch. **It never slows down while recording.** Otherwise:

| When | Slower checks |
|---|---|
| Far away: Alerts alone, or far from the end of a Live Route's straight part (half the way to the edge of its margin) | Based on distance at 120 km/h, at most 30 minutes apart, or 2 hours from 300 km (about 190 miles). After a flight, that can be up to 2 hours late, plus any Android delay. Opening the app checks straight away. Within about 4 km (2 minutes away), checks are back to normal, as Android can be a minute or more late for a check. If both are on, whichever needs checking sooner decides. |
| Still for 5 minutes, in the same cases | Every 10 minutes |
| Still for 1 hour, on a Live Route | Every 5 minutes |

- **Both far away and still:** the longer wait applies. Movement switches back to the distance rule.
- **Starting again:** the slowdown for being still ends when the motion sensor detects movement or a check shows you've moved. The distance rule can still apply. This also works without the sensor, but the app could notice up to 10 minutes late, or 5 minutes after you've reached the Route. You could miss a turn or an Alert in that time. If the sensor isn't reliable on a real phone, leave it out and use only the timed checks.
- **If a slow check can't get a usable Position:**
    - With a Live Route, GPS stays on and the 5-minute GPS lost timer starts. Once it has arrived, it needs no GPS.
    - With Alerts alone, it tries for 1 minute and posts the GPS lost notification, then waits 10 minutes, or 2 hours if you must still be at least 300 km away (at up to 120 km/h since the last usable Position). It doesn't post it again until GPS has recovered. Otherwise, being indoors could keep GPS on all day.
- **Restarts:** Live Routes and the Alerts switch come back when the app is next opened, the same way recording does. There's no notification after a restart for now. See [open questions](open-questions.md).
- **Permissions:** Live Routes and Alerts need precise location. Start and the Alerts switch ask for it if the app only has approximate location. They don't need background location. The only new permission is `VIBRATE`, which doesn't show a prompt. If notifications are blocked, the phone can still buzz.

## Building it

1. Make mocks and get them approved before writing any app code. They cover the toolbar, planner, status row (Live Route alone, with recording, and off the Route), Find way back, Alert editor and Alerts screen. Include a narrow phone with large text.
2. Build one release in three commits:
    1. Measure and the save wording
    2. Live Routes, with the shared checker and GPS service
    3. Alerts
3. Write the progress, on/off, Alert and GPS timing rules as plain functions on immutable data. For progress, that's (Route, previous state, Positions) → (new state, buzzes).
4. Test batches, GPS jitter and these four walks:
    - Staying on one side of a figure eight at its crossing.
    - Turning back on a large loop.
    - Turning back partway through a double circuit. The app assumes the place closest to the previous progress.
    - Walking a loop in the opposite rotation.
5. Try the timings on recorded Tracks. Then test GPS (including under trees), buzzing, the motion sensor and battery use on a real phone.
6. Add **Live Route** and **Alert** to `GLOSSARY.md`, and update `PRIVACY.md` and the Route notice. The notice will say that not feeling a buzz doesn't guarantee you're on the Route. Remove "Live route" from the open questions.
7. Review screenshots of the real app before it ships.

## Decided while building

- **Gaps in a Track** aren't part of the Route, and Save keeps them.
- **Save** uses a global layer, "Saved routes", as a Live Route isn't kept with one Map.
- **Far away** starts at about 4 km, not 1 km, because Android's alarms are too inexact for waits under 2 minutes.
- **Alerts alone:** if GPS is left on and finds nothing for 5 minutes, it goes off for 10 minutes (2 hours if very far away), as it does when a 1-minute check finds nothing.
- **Alerts are stored apart from Features**, by Feature id. An open Map could otherwise overwrite a Once Alert that had turned itself off.
- **Tracks:** a Track's Alert isn't checked while it's being recorded.
- **Starting or resuming a Live Route** forgets how long you'd been still, so checks don't start out slow.
- **New ways use the Trails of the last Maps opened**, held in memory: after a restart, until a Map is opened, they're straight. Up to 3 Maps' are kept until navigating stops. Opening a fourth drops the one farthest from you (or if equally near, from the way ahead). A Map's include those kept with Maps near it. When the Map is opened, those are used once they've been read; until then, or if there isn't the memory for them, what was kept of that Map before stays. Finding more Trails doesn't change a way being followed, so it never buzzes. A Trail that's deleted, or no longer a Trail, is taken out of all of them, unless a copy of it still is one: in a Global layer, on that Map or one near it, or in its PDF. One that's only hidden, or whose Map lost only its file, isn't.
- **From one Map's Trails to another's:** each leg's way is found along one Map's Trails to the place on them nearest the Stop. It can change to another Map's on the way there, where they come within 25 m, or from that place, as a Trail often stops at a Map's edge. It has to be found at once: a straight part is followed as it is, so no new way would be found from there. The Maps' Trails aren't joined into one network: that would be slow, and the same Trail drawn a little apart on two Maps would become a tangle.
    - Of the ways found, the one that costs least is used: its length, plus 5 m for each metre off trail, and as much again before its first Trail when it's from where you are, so you aren't sent off the Trail you're on for one a little better.
    - Using any but the last Map's Trails costs 500 m, as Maps draw the same Trail a little apart.
    - It changes at the place that costs least, not where the Trails first meet, as that can be one that goes nowhere. It changes twice at most, and only on the way to that nearest place: a Trail of another Map's that isn't met on it can be missed.

## Follow-ups

- Navigate from the Tracks & features screen. It needs the Live Route's status and Stop there first.
- Recent: open a Map that covers the place, if the open one doesn't.
- Pausing or stopping a recording with the screen off can lose up to 30 s of Positions still held in the batch. It could before this too.
- End the service exactly when an Until Alert's time is up.
- Small ones from the reviews: a message if a Live Route can't be saved; a Live Route can be lost if the app dies just after Start; "GPS is back" can show an earlier time than "GPS lost"; the silent GPS lost notification for Alerts can repeat after a Live Route; saving an unchanged Alert can count Positions from just before; an Until Alert can miss its last batch; a continued Track's saved side can be out of date after a restart; a too-short Track can leave its unused Alert in storage; changing the font size while the battery notice or "Turn alerts on?" is open closes it; a sound's AudioTrack can stay allocated until the next sound; changing "Only while recording or navigating" can cause an early check or repeat the silent GPS lost notification; resuming a route during a sound can refresh GPS once more; TalkBack may not read "~" as a guess.
