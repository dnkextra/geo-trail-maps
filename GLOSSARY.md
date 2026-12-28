# Geo Trail Maps

An offline viewer for georeferenced maps used outdoors, with track recording, Features people add or import, and basic navigation.

## Maps

**Map**:
One imported georeferenced map (today, a geospatial PDF), kept in the Library.
_Avoid_: PDF, GeoPDF, document

**Library**:
All the Maps a person has imported, grouped into Folders, with an Archived section. Shown in the UI as "My Maps".
_Avoid_: Map list, collection

**Folder**:
A named group of Maps in the Library.
_Avoid_: Directory, tag

**Map area**:
The part of a Map's page that is actually mapped, inside its neatline. Being "on a Map" means being in its Map area.
_Avoid_: Bounds, extent

**Off-map area**:
A Map with no file of its own, for somewhere no Map covers: just the Basemap, around where it was made. It's kept in the Library (named for the day) once anything is added to it, and its Map area grows to take in what's added. A Map deleted with its Features kept isn't one: it keeps its name and Map area, and its file can be put back.
_Avoid_: Blank map, empty map

**Basemap**:
Online tiles drawn under and around a Map, so you can see past its edges.
_Avoid_: Background map (outside the Settings label)

**Map line**:
A line that is part of a Map's own picture, as opposed to a Line someone added on top. Picking one makes a new Line from it.
_Avoid_: Printed line, PDF line, artwork, visible line

## Features and layers

**Feature**:
Anything a person draws, records or imports onto Maps. Every Feature has a shape: a point, a line or an area.
_Avoid_: Placemark, marker, object

**Point**:
A Feature whose shape is a single spot. Drawn as a pin. (Lowercase "point" is just geometry.)
_Avoid_: Placemark, waypoint, marker

**Line**:
A Feature whose shape is a line and that means nothing more. A saved Route becomes a Line.
_Avoid_: Path, polyline

**Area**:
A Feature whose shape is a closed area.
_Avoid_: Polygon, region

**Track**:
A Feature that is a record of where someone went and when: a line with times, recorded in the app or imported. A line with no times is a Line, even if it came from a GPX track.
_Avoid_: Recording, trip, log

**Position**:
Where the device was at a moment, as GPS reported it, with its accuracy. A Track is made of recorded Positions; "your position" is the latest one.
_Avoid_: Fix, GPS point, location

**Raw positions**:
Every Position GPS reported while a Track recorded, including those left out of the Track for poor accuracy or for being too close to the last point, with their accuracy, speed and bearing. Kept with the Track so it can be smoothed later. Shown in the UI as "Raw GPS".
_Avoid_: GPS log, jitter

**Track segment**:
One unbroken part of a Track. A Track is a single Track segment unless it has gaps, which aren't counted or drawn, such as a pause with movement or continuing the Track from elsewhere.

**Layer**:
A named group of Features that can be shown, hidden, exported or deleted together.
_Avoid_: Folder, collection

**Default layer**:
The Map layer that every Map has, holding the Features drawn on that Map, which start there. Hiding it hides it on that Map only. Shown in the UI as "My features on this map", and among another Map's Nearby features as "My features".

**Global default layer**:
The one Global layer holding drawn Features that were moved to all Maps. Shown in the UI as "My features on all maps".

**Scope**:
Whether a Feature or Layer is kept with one Map or with all Maps. A drawn Point, Line or Area has its own, starting with the Map it's drawn on, and shown in the UI as "Keep with". For the rest their Layer decides: an imported one's is chosen on import ("Keep with"), and can be switched ("Keep with all maps"), Tracks recorded in the app and saved Routes are on all Maps, and Trails stay with their Map.
_Avoid_: Visibility (that's shown or hidden)

**Nearby features**:
Features kept with another Map, archived or not, that reach or come near the open one, and so show there too unless that's off in Settings. There's one of each: changing it on either Map changes it on both, but which Layers and Maps of them are shown is each Map's own choice. Shown in the UI as "From" and the Map's name.
_Avoid_: Shared features, linked features

**Map layer**:
A Layer kept with one Map. On Maps near it, its Features are Nearby features.

**Global layer**:
A Layer kept with no one Map, whose Features each show on every Map they reach or come near, erring toward showing. One that does shows whole, past the Map's edge too. Each Map shows or hides the Layer for itself; an imported file starts hidden on all of them, or, if it was kept with one Map first, on all the others. All of them are listed on the "Tracks & features" screen, from My Maps.
_Avoid_: Shared layer, all-maps layer

**Alert**:
A buzz set on a Feature, for arriving there, leaving it, or both. A Feature can have one, and it isn't exported. Where the kind isn't clear, users see "Proximity alerts".
_Avoid_: Geofence, reminder, alarm

## Trails and finding the way

**Trail**:
A Line or Map line that Routes go along. Usually it stands for a real trail on the ground, but it can be any traversable line, such as a shortcut someone walked. Map lines in a Map's own trail, path or road layers are Trails from the start.
_Avoid_: Path, walkable line, traversable line ("impassable" is reserved for barriers, which don't exist yet)

**Junction**:
Where Trails meet or nearly meet, so a Route can turn from one to another.
_Avoid_: Node, intersection

**Route**:
A way someone could go between Stops, along Trails, going straight across any Off-trail parts.
_Avoid_: Directions, path

**Navigation panel**:
Where a Route is set up before Start: its Stops, or a Line or Track and which way to go along it, whether it starts from where you are, and whether it goes along Trails. In code, everything before Start is named after it (NavigationPanel, navigationPanelOpen) and everything after is named after the Live Route.
_Avoid_: Planner, plan

**Live Route**:
A Route being navigated, from Start until it's stopped, through its Stops, with how far along it someone is and which Stops they've reached. Like a satnav's, it's replaced by a new way from where they are when they leave it, and when its Stops change. It's a copy, so changing what it was made from doesn't change it. The action is "Navigate", and users see "Navigation" rather than this name.
_Avoid_: Navigation, guidance, followed route

**Stop**:
A point a Route starts from, goes through, or ends at.
_Avoid_: Waypoint, destination

**Leg**:
The part of a Route between two consecutive Stops, or of a Distance between two of its points.
_Avoid_: Segment, section

**Off-trail**:
A part of a Route with no Trail, measured straight and drawn dashed.

**Distance**:
A straight-line measure between points, with its bearing.
_Avoid_: Measurement, straight route
