# Live Routes and Alerts

This is the agreed design, and the mocks have been approved. It's built on the local branch `live-routes-and-alerts`, but hasn't been tried on a phone yet.

## Why

You plan a Route, then walk it from memory with your phone in your pocket. The phone buzzes when you leave the Route and when you're back on it, so you only need to take it out when you feel lost. It has to work well on real walks without using much more battery than recording does today.

## Measure and Navigate

- **Toolbar:** Add · Measure · Navigate · Track · Layers. Measure is the old Navigate, with Trails, Distance and Save line. Navigate is only for Live Routes, and doesn't have the Trails and Distance chips. Check that all five buttons fit on narrow screens and with large text.
- **Save buttons:** Save point, Save line and Save area. Measure also says Save line. A Live Route says **Save as line**, because it saves a copy.
- **Planning:** one tap on the map gives a Route, and each further tap adds a Stop.
    - **Start from: My position | On the map** is always visible. It's My position if, when Navigate opens, there's a recent GPS position on this Map, and otherwise On the map (so also without GPS, location or permission). After that, only the user changes it, as what they've seen is what they should get.
    - The start on the map is kept apart from the Stops. The first tap sets it when it's needed, so also after a destination was given. Changing Start from never changes the Stops, and keeps a start that was tapped. Undo takes back taps in order. From My position, the start moves with you until you press **Start**, then stays fixed.
    - **Find route** (on a Point or a long press) opens the same panel with the destination filled in, but with **Save line** and **Navigate** instead of Start. It shows the path and distance, and nothing starts until one is chosen. Save line saves it like Measure does. Without trails, Add trails replaces Save line.
    - The Route can be partly or entirely Off-trail. Add trails is still available.
    - You can press Start at home, because nothing buzzes until you reach the Route.
- **Navigating a Line or Track:** **Navigate** on its sheet uses its exact shape. Its ends are the Stops, and it starts in the direction it was drawn. The original never changes. To navigate a measured line, save it first, then use Navigate on its sheet.
- **Wording:** the thing is a **Live Route** and the action is **Navigate**. The planner's button is "Start" and the ending action is "Stop navigating". Notifications say things like "Navigating · 2.3 km left" or "Off route · 60 m away".

## Live Route

A Live Route is a Route being navigated, along with its progress, direction and reached Stops.

- **The Route:** there's one at a time. It's a separate copy, so editing or deleting the original Line, Trails or Map doesn't affect it. It's never changed as you move, even by rerouting (see below). It keeps going off the Map or while another Map is open, and shows on every Map it crosses. Recording is separate, and starting a Live Route doesn't ask whether to record.
- **Progress:** of the places on the Route within the margin, the app picks the one closest to your previous progress. That's how it tells overlapping parts apart. Only the parts you've walked fade. There's only one way of following, and it's always aware of direction. A Line Alert does the job when direction doesn't matter. Both use the same checker, margin, history and notification.
- **Stops:** they're taken in your current direction. Once reached or skipped, they turn grey and stay grey, even if you turn back.
- **Joining:** there are no buzzes until you first reach the Route, and that gives the Arrived buzz. You can join anywhere along it. Any Stops before that point are skipped.
- **Rejoining:** if you leave and rejoin further along, it counts as having followed the Route to there. The app detects this automatically. Where parts overlap, it uses the next pass ahead.
- **Changed course:** turning back, or jumping to another part of the Route without leaving it, gives this buzz. After about 2 minutes going that way, it becomes the expected direction. Joining in the opposite direction works the same way.
    - **GPS drift:** while someone stands still, GPS can drift slowly by several times its accuracy. So turning back (and back on course) takes the margin plus 10 m (or half of a shorter Route), or 4 times the accuracy if that's more, and has to last 10 s. The accuracy is the worse of the current Position's and the furthest one's, as one wrong Position ahead would otherwise make the real ones look like turning back. Being sure of the direction, which arriving needs, takes at least 3 times the accuracy.
    - With simulated drift, standing still for 30 minutes gave none of these buzzes. Before, it often gave Changed course, Back on course, then Arrived, especially on short Routes. In exchange, turning back is noticed later with poor GPS: after about 45 m at 5 to 10 m accuracy, 90 m at 20 m and 150 m at 30 m. On a very short Route, it may not be noticed at all.
- **On and off:** you're off after 10 s beyond the margin, and back on after 10 s within half of it. These times come from the Positions themselves. The margin defaults to 25 m and can be set from 10 to 100 m. If accuracy is worse than the margin, it's used instead. Positions worse than 50 m are ignored for buzzing.
- **Find way back:** this never changes the Live Route. It's a temporary path along Trails, made in the planner, and you see it before accepting it.
    - It rejoins the Route where you left, unless you tap another place on the Route. You can add Stops.
    - Being on either the path or the Route counts as on. Leaving both buzzes.
    - The path disappears when you rejoin the Route or remove it.
    - With a path already (chosen or automatic), the button is **Find different**, under "Way back". That path stays in use, but hidden, until you choose another. Closing the planner keeps it.
    - Reroute never replaces a path you chose while you're on it. If you leave it and look at the map, it can.
- **Rerouting:** always automatic, with no setting. If you're off the Route when you look at the map, the app finds a way to the next Stop in the expected direction (or the end, if there isn't one). It uses that only as far as where it first gets back to the Route (within half the margin, as for being back on it), and the Route takes over from there. So if it's 100 m to the Route and then 2 miles along it to the Stop, the way back is 100 m. Reaching the Route past that Stop doesn't count, as it would skip it. Where parts of the Route overlap, it rejoins the next part ahead. If it doesn't reach the Route sooner, it goes all the way to the Stop. The Route and its Stops don't change. Nothing is found in the background, so it uses no extra battery with the screen off.
    - It starts from a Position less than 10 s old and accurate to 50 m or better, and uses the open Map's Trails if you're on that Map. At least some of the way has to be along Trails. Otherwise you stay off the Route, and it tries again every 15 s while the map is on screen.
    - Nobody chose it, so being on it still counts as being off the Route. There's one Off buzz on leaving the Route and one On buzz on getting back (unless it's Arrived or Changed course). Leaving or rejoining an automatic way back is silent and isn't in Recent. The status says "Rerouted" while on it. To be buzzed for leaving a way back, choose it with Find way back.
    - If you leave it with the map on screen, it finds a new one. Otherwise the old one stays until you next look. The distance left then counts the straight line to it, with "~".
    - Removing a way back stops it until you've been back on the Route, choose a way back, or restart the app. The details say so. It also waits while Find way back is open. It doesn't happen while paused. It does after arriving.
    - **Before reaching the Route**, from when you press Start, it finds a way to the Route's start, as far as where it first gets to the Route (anywhere, as it can be joined anywhere). At most 60 m (about 200 ft) of it can be off trail. This limit doesn't apply once you've reached the Route. There's none if you're within the margin of the Route. It's only shown and counted in the distance: nothing buzzes until the Route is reached. It's forgotten after 10 s off it, and another is found when you look at the map. It's called **Way to the route**, with **Remove**. Once removed, no other is found until you've reached the Route or restarted the app.
    - This also suits a tiny route at a lodging or car, left running (and muted, if you like), to see how far it is to get back by looking at the map. It has to be reached once first. It uses GPS like any Live Route.
- **Mute this route:** a switch in the details, off for each new route. It stops all the Live Route's buzzes and sounds, including GPS lost. Its silent notifications and Recent carry on, and Alerts still buzz.
- **Pausing:** Pause is in the status row (when no Track is there too), the details, and the notification (unless you're also recording). While paused, there are no buzzes, progress doesn't change, and the route doesn't use GPS. It stays paused after a restart. Resuming is done in the app, as for a Track.
    - Resuming works like a break in GPS. The part passed while paused isn't faded, and being further along isn't a Changed course, but Stops passed on the way count as reached. Being off the Route buzzes Off after 10 s. Being far enough back along it is a Changed course.
- **Ending:** you arrive when your progress reaches the end in your current direction. That shows Arrived but doesn't end the Live Route, and walking back is a Changed course. **Stop always asks and offers Save as line**, before or after arriving. Save as line is also in the details the whole time. The notification's **Stop navigating** button opens the app to ask, because a notification can't show the question.
- **Status row:** there's one row, which splits in half when you're also recording. Tapping a half opens its details and controls, so Pause is one tap further away while both are running. It shows the distance left.
- **Distance left:** there's no setting. It's always everything left to walk: the way back plus the Route from where it rejoins. Off the way back, it adds the straight line to it. Without one, it's straight to where you left the Route, then the rest from there, with "~" as it's an estimate. Where you left is used because the closest part could be much further along a loop or out-and-back. Before reaching the Route, without a way there, it's straight to its start (where rerouting heads), then all of it. Within 50 m, it's from the closest part instead, and on a loop that's its start rather than its end. While paused, it's just what's left of the Route. If the map's Position is more than 50 m from the Route or way back (and is recent and accurate enough for buzzing), the total counts getting back and the status says "Off route", even before the checks say you've left. If it's not recent or accurate enough, the last Position that was checked is used.
- **Recent** in the details lists what has happened on this Live Route (leaving it, getting back on it, Stops, arriving, GPS lost and so on), newest first. It shows 3, each on a line with how long ago it was, then **Show all**. Tapping one shows it on the map. It keeps the last 50, apart from those for Alerts, until the route is stopped or replaced (the dialogs say so). Events from before this was added don't say which route they're from, so they're on the Alerts screen until cleared.
- **While one is running:** Navigate on the toolbar opens its details. Starting another asks before replacing it.

## Approved in the mocks

- **Colours:** the planned Route and the Live Route are blue, and Measure stays red. The way back is purple. The Live Route's part of the status row turns orange when you're off the Route. The Track being recorded is drawn over the faded part of the Route.
- **Toolbar with large text:** the five buttons have equal widths, and their labels stop growing when they run out of room. "Stop track" can use two lines.
- **Split status row with large text:** each half drops its icon and shows only its main number, such as "Off route / 360 m".
- **Find way back** is in the Live Route details. Tapping the Route chooses where to rejoin, and tapping anywhere else adds a Stop. **Use path** accepts it.
- **No Trails:** Start still works, with **Add trails** beside it.

## Alerts

- **Setup:** each Point, Line, Track or Area can have one Alert. Choose Arrive, Leave or Both, then **Once, Always or Until a date and time**. The default is Arrive, Once. Points use a distance of 100 m by default, Lines and Tracks use the margin, and Areas use their edge.
- **Firing:** Arrive fires at the edge or distance, and Leave fires a full margin beyond it. Each needs 10 s. A repeating Alert can't fire again until you've crossed back. A Once Alert turns off after firing. An Until Alert fires every time, then turns off when its time is up. You can turn either back on.
- **If you're already there:** Arrive waits until you've left and come back, but Leave can fire the first time you go. This applies when an Alert or the Alerts switch is turned on, and after the Feature or its Alert is edited.
- **Where they work:** Alerts in a Global layer work everywhere. Alerts in a Map layer work only when that Map was the last one opened. Hiding a Layer doesn't silence its Alerts. Alerts aren't exported, and deleting a Feature deletes its Alert.
- **Only while recording or navigating:** one setting for all Alerts, in Settings and off by default. Alerts then never use GPS by themselves. Paused Tracks and Live Routes don't count. Each time recording or navigating starts again after neither was running, Alerts start again, so being there already doesn't fire. Switching from one to the other without a break doesn't restart them.
- **Battery notice:** the first time an Alert with no end time is saved (Once or Always, unless the setting above is on), a dialog explains what affects battery use and how to use less. Its buttons choose **Any time** or **Only while recording or navigating**. **How alerts use battery** in Settings shows it again.
- **Adding one:** the Feature's sheet has "Add alert", or a summary such as "Alert: arrive · once". Both open the same editor. If the Alerts switch is off, saving asks "Turn alerts on?".
- **Names:** users see **Navigation**, not Live Route, which is only for the code and these docs. Alerts are **Proximity alerts** wherever the kind isn't clear (the menu, its screen, Settings and notifications), but just alerts on a Feature or once that's clear.
- **Try the buzzes** opens a list that says what each buzz means. Tapping one plays it.
- **What's global:** everything that applies to all maps, routes and Alerts is in Settings, in sections: General, Background maps, Recording, Navigation, Proximity alerts, Navigation and proximity alerts (what they share), and About. A setting with several options shows the current one, and opens them in a dialog. Longer text opens too.
- **Alerts screen:** this is called **Proximity alerts**, as is its item in a map's menu. It opens from there, and is about that map. It has one switch for this Map's Alerts, a link to the Alerts section of Settings (which also shows whether they're on), this Map's Alerts and those that work everywhere, and an on/off switch for each. Tapping an Alert opens its editor, as its arrow shows, with a line between that and its switch. **Recent** keeps the last 50 times Alerts went off (and GPS was lost for them), with their time and place, but not Live Route events. Tapping one with a pin shows it on the map. **Clear** only clears these.
    - The switch for this Map's Alerts is on by default, and doesn't change each one's own switch. It doesn't affect those that work everywhere. When it's turned back on, they start again.
    - Saving an Alert that can't go off, as all Alerts or this Map's are off, asks whether to turn them on. Its row in the Feature's sheet says which are off.
    - Going back from Settings returns to the Alerts screen, with the map as it was.
- **Live Route details:** what's needed on a walk comes first. From the top:
    1. The title, with **Save as line** beside it, and the status.
    2. **Pause** (or **Resume**) and **Stop**, on one line.
    3. **Find way back** or, with a way back, **Find different** and **Remove** on one line under "Way back". With large fonts, buttons that don't fit go on lines of their own.
    4. Stops, then Recent.
    5. **Settings**, closed at first, with what's on under its title. It has the switches, under **All routes** (also in Settings) and **This route only**.

## Buzzes and notifications

| Buzz | Pattern | Also used for |
|---|---|---|
| **Off** | Long and strong, twice | Leave Alerts, GPS lost |
| **On** | Two short, light buzzes | Arrive Alerts |
| **Changed course** | Three quick buzzes | |
| **Arrived** | Long and gentle | First reaching the Route, including when starting on it |

- **Reaching a Stop** doesn't buzz. It only appears in Recent.
- **Several events in one batch:** Recent lists them all.
    - A Live Route buzzes only if where you ended up has changed. Arrived and Changed course buzz only if they still apply.
    - Every Alert that fires posts a notification, with at most one Alert buzz per batch.
    - The Live Route buzzes first, then there's a short gap before the Alert buzz.
- **GPS lost:** after about 5 minutes without a usable Position, a Live Route posts "Can't tell if you're on the route" and gives the Off buzz, at most once every 30 minutes.
    - **Mute for this route** silences that buzz. Leaving the Route still buzzes as usual.
    - When GPS comes back, it gives the On or Off buzz, but only if losing it buzzed.
    - Alerts alone get only a notification.
    - The times when the app turns GPS off on purpose between slow checks don't count as GPS lost.
    - The check can run late while the phone sleeps. It can't warn you if the app is killed or the phone dies.
- **Buzzes in Settings:** Live Routes and GPS lost (under Navigation), Alerts (under Alerts), and, under Navigation and alerts, Play a sound with each buzz, Buzz on silent / Do Not Disturb, and Try the buzzes. All the switches are on by default except the sound. Buzz on silent / Do Not Disturb is one setting for everything. Buzzes use the alarm type, which normally works on silent. The help text says phone settings can still block buzzes. Sounds follow each buzz's rhythm, with a different pitch for each type. They use the notification volume and never play on silent, vibrate or Do Not Disturb, even when buzzes do.
- **Notifications:** event notifications make no sound and disappear after 10 minutes. One ongoing notification lists what's running. Android allows three buttons, so they're used in this order:
    1. While recording, Pause and Stop recording.
    2. With a Live Route, Pause (unless recording) and Stop navigating.
    3. **Alerts off**, but only if there's room. With all three running, you turn Alerts off in the app.

## GPS and battery

One foreground service handles recording, Live Routes and Alerts. It only runs while you're recording, have a Live Route that isn't paused, or have the Alerts switch on with an Alert that could fire (only with one of the other two, if Alerts are set that way). Otherwise, GPS is only used while the map is open on a lit screen, where it works as usual.

It normally gets a Position every 2 s, delivered in batches of up to 30 s when the screen is off. Each Position has its own time, so the checks can replay a batch. **It never slows down while recording.** Otherwise:

| When | Slower checks |
|---|---|
| Far away: Alerts alone, or before reaching the Route | Based on distance at 120 km/h, at most 30 minutes apart, or 2 hours from 300 km (about 190 miles). After a flight, that can be up to 2 hours late, plus any Android delay. Opening the app checks straight away. Within about 4 km (2 minutes away), checks are back to normal, as Android can be a minute or more late for a check. If both are on, whichever needs checking sooner decides. |
| Still for 5 minutes, in the same cases | Every 10 minutes |
| Still for 1 hour, after reaching the Route | Every 5 minutes |

- **Both far away and still:** the longer wait applies. Movement switches back to the distance rule.
- **Starting again:** the slowdown for being still ends when the motion sensor detects movement or a check shows you've moved. The distance rule can still apply. This also works without the sensor, but the app could notice up to 10 minutes late, or 5 minutes after you've reached the Route. You could miss a turn or an Alert in that time. If the sensor isn't reliable on a real phone, leave it out and use only the timed checks.
- **If a slow check can't get a usable Position:**
    - With a Live Route, GPS stays on and the 5-minute GPS lost timer starts.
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

- **Out-and-backs:** turning round within the margin of where the Route itself turns isn't a Changed course.
- **Rejoining:** up to 100 m behind where you left counts as rejoining there, not on a later pass.
- **Back on course:** turning back and then on again within the 2 minutes gives the On buzz.
- **Arriving:** this needs a clear direction first, so starting at the far end isn't arriving. It takes at least 3 times the GPS accuracy, so joining closer to the end than that doesn't arrive. You can't arrive across a gap in a Track.
- **Gaps in a Track** aren't part of the Route, and Save as line keeps them.
- **Save as line** uses a global layer, "Saved routes", as a Live Route isn't kept with one Map.
- **Find route** always shows a route, so the old direction arrow is gone.
- **Far away** starts at about 4 km, not 1 km, because Android's alarms are too inexact for waits under 2 minutes.
- **Alerts alone:** if GPS is left on and finds nothing for 5 minutes, it goes off for 10 minutes (2 hours if very far away), as it does when a 1-minute check finds nothing.
- **Alerts are stored apart from Features**, by Feature id. An open Map could otherwise overwrite a Once Alert that had turned itself off.
- **Tracks:** a Track's Alert isn't checked while it's being recorded.
- **Starting or resuming a Live Route** forgets how long you'd been still, so checks don't start out slow.

## Follow-ups

- Navigate from the Tracks screen. It needs the Live Route's status and Stop there first.
- Recent: open a Map that covers the place, if the open one doesn't.
- Pausing or stopping a recording with the screen off can lose up to 30 s of Positions still held in the batch. It could before this too.
- End the service exactly when an Until Alert's time is up.
- Small ones from the reviews: a message if a Live Route can't be saved; a Live Route can be lost if the app dies just after Start; "GPS is back" can show an earlier time than "GPS lost"; the silent GPS lost notification for Alerts can repeat after a Live Route; saving an unchanged Alert can count Positions from just before; an Until Alert can miss its last batch; a continued Track's saved side can be out of date after a restart; a too-short Track can leave its unused Alert in storage; changing the font size while the battery notice or "Turn alerts on?" is open closes it; a sound's AudioTrack can stay allocated until the next sound; changing "Only while recording or navigating" can cause an early check or repeat the silent GPS lost notification; resuming a route during a sound can refresh GPS once more; rerouting carries on under the Alerts screen; TalkBack may not read "~" as a guess.
