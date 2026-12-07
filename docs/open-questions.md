# Open design questions

Questions raised while building the [glossary](../GLOSSARY.md) and not yet decided. When one is settled, record it as an ADR in `docs/adr/` if the decision is hard to reverse, or just delete it.

## Are a Global layer's settings global, or per Map?

A Feature's content (name, notes, shape, times) is the same on every Map: continuing a Track from any Map grows the one Track. What is undecided is the Layer around it. Today a Global layer is stored once (one name, colour, trail use), and only its visibility is per Map. Early instincts lean toward per Map:

- Renaming the Layer on Map X: probably *not* renamed on Map Y.
- Hiding one Track on Map X: probably still shown on Map Y. Today only whole Layers can be hidden per Map.
- Using the Layer as trails on Map X: unsure.
- Deleting the Layer on Map X: maybe only from X, with a clear prompt.

One possible model: global Features shown through each Map's own Layers, with settings inherited from a default until a Map changes them. That risks over-engineering.

## Taking ownership of a global Feature

Could a person make a private copy of a global Feature to change, or claim it for one Map?

## Continuing a Track kept with one Map

Today, continuing it makes its Layer global, and the app says so. Someday the person could choose instead.

## Linking copied shapes

Today a Feature made from another shape (a Line picked from a Map line, a Route saved as a Line) is an independent copy. Should any of these ever stay linked, so that one updates when the other changes? Whatever the answer, a Track's record shouldn't change because of something built from it.

## Map lines that are Trails from the start

Map lines in a Map's own layers named like trails, paths or roads are always Trails, and can't be switched off. A wrongly named PDF layer, or a road you don't want to walk on, can't be corrected.

Proposed direction: only Lines are Trails. On import, the app makes Lines from those Map lines (as *Pick from map* does by hand), in a Layer of their own used as trails, kept apart from "From the map" so the whole guess can be switched off at once. Things to weigh: storage for maps with thousands of such lines, running it once on maps already imported, and a way to extract again if detection improves. If adopted, the Trail entry in the glossary becomes "a Line that Routes go along".

## Live Routes and Alerts after a restart

Once Live Routes and Alerts exist: after the phone restarts, Android won't let the app start using location in the background unless it has the background-location permission, which the app avoids. So a Live Route or Alerts that were on stay off, without saying so, until the app is next opened. Much the same can happen if Android kills the app.

One option is a notification after a restart ("Open to resume your live route and alerts") that doesn't turn GPS on. It needs the run-at-startup permission, which doesn't show a prompt. It wouldn't help when the app is killed without a restart. Left out of the first version.
