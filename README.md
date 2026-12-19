<div align="center">

# 🏛️ UWL Campus Navigator

**Pick two buildings. Get the shortest walk between them.**

A desktop map of the University of Wisconsin-La Crosse campus that finds the best route with Dijkstra's algorithm, prefers sidewalks, and can optionally cut through buildings.

![Java](https://img.shields.io/badge/Java-Swing%20%2B%20AWT-ED8B00?logo=openjdk&logoColor=white)
![Algorithm](https://img.shields.io/badge/algorithm-Dijkstra-8A2BE2)
![Map](https://img.shields.io/badge/map-satellite%20image-2E7D32)
![Status](https://img.shields.io/badge/status-in%20use-yellow)

</div>

---

## 🎓 Why I built this

I met Dijkstra's algorithm in my Software Design 3 class, sophomore year. It was a clean idea on a whiteboard, and I wanted to see it do something real. A campus is a graph you already walk every day: buildings are the destinations, sidewalks are the edges, and "what's the fastest way to class?" is a shortest-path question. So I built the tool for myself and my classmates, starting with the walks between the Wing Technology Center, Centennial Hall and the Student Union.

## ✨ What it does

| Feature | What you get |
| --- | --- |
| **Pick a route** | Choose *A* (where you are) and *B* (where you're going) from the lists, or click two buildings on the map. |
| **Best door, automatically** | Buildings can have several entrances. The search starts from all of them at once and picks the best one to leave by and the best one to arrive at. |
| **Real distance and time** | Meters, feet and a walking time (1.4 m/s) once the map scale is calibrated. |
| **Sidewalks first** | The walkway network follows the real paths on the satellite image. Routes stay on sidewalks by default. |
| **Cut through buildings** | An option lets routes pass through a building when it is shorter. The summary says which buildings it cuts through. |
| **Zoom and pan** | Scroll to zoom in, drag to pan once zoomed. The map stays put at the default view. |
| **Dark and light themes** | Dark by default, with a switch for light. Your choice is remembered. |
| **Built-in editor** | Place buildings and entrances, trace walkways, rename and remove buildings, set the map scale. Everything saves to a plain text file. |

## 🏗 Architecture

```mermaid
flowchart LR
    I[campus_map.png<br/>satellite image] --> M[MapPanel<br/>drawing, zoom, editor]
    D[(campus_graph.txt<br/>buildings, waypoints, edges)] <--> G[CampusGraph<br/>graph + Dijkstra]
    G --> N[CampusNavigator<br/>window, route summary]
    G --> M
    N <--> M
    T[Theme<br/>dark / light] --> N
    T --> M
```

`CampusGraph` loads the data file and holds the graph. Both the window and the map ask it for routes. The editor writes changes back to the same file.

## 🧠 How the routing works

The campus is a weighted graph. Waypoints along the sidewalks and building entrances are nodes, walkway segments are edges, and an edge's weight is its length in map pixels.

1. **Multi-source Dijkstra.** Every entrance of the starting building begins at distance 0 in a priority queue, so one search finds the best way out of the building.
2. **Best arrival.** The route ends at whichever entrance of the destination building is closest.
3. **Shortcuts are optional edges.** Edges that run through a building are marked `I` in the data file and the search skips them unless **Allow cutting through buildings** is on.
4. **Pixels become meters** with a calibrated scale, so the same path gives you distance and walking time.

## 🧭 Technical decisions

| Decision | Reason |
| --- | --- |
| Dijkstra, not A\* | The graph has about a thousand nodes, so a route takes microseconds. Dijkstra is already fast enough, easier to explain, and easy to verify. |
| Plain-text data file | `campus_graph.txt` is readable, easy to diff in git, and editable by hand if the editor ever isn't enough. |
| Building as a first-class object | A building has one or more entrances, so "go to Centennial Hall" works whichever door is best. |
| Walkway network traced from the image | I detected the tan walkway color on the satellite map, thinned it to centerlines, kept the paths that building-to-building routes actually use, and bridged small gaps (tree shade, lawns) with penalized links. |
| Shortcuts as flagged edges | Cutting through a building needs no second algorithm, only an edge type the search can skip. |
| Nimbus look and feel | It is the one built-in Swing look that can be fully recolored, which makes the dark theme possible without extra libraries. |
| No dependencies | Plain Java and the JDK. Nothing to install beyond a JDK. |

## ▶ Quick start

**Prerequisites:** a JDK, Java 11 or newer.

From the repository root (the app finds `campus_map.png` and `campus_graph.txt` in the root or in `src/`):

```bash
javac src/*.java
java -cp src CampusNavigator
```

The window opens maximized with the dark theme.

## 🎮 Using the map

| Action | Result |
| --- | --- |
| Click a building | First click sets *A*, the next sets *B*, a third starts over |
| Scroll wheel | Zoom in toward the cursor (back out to return to the default view) |
| Drag on the map | Pan, only while zoomed in |
| **+ / − / ⌂** buttons | Zoom in, zoom out, reset the view |
| **Allow cutting through buildings** | Let routes pass through buildings |
| **Show walkway network** | Draw every waypoint and edge (dashed orange lines are building shortcuts) |
| **Light theme** | Switch themes |

## ✏️ Editor

Click **Edit walkways and buildings** to open the editor tools.

| Action | Result |
| --- | --- |
| Click empty map | Add a waypoint, connected to the selected node |
| Pick a name in **Buildings to place**, then click the map | Place that building's entrance (Esc cancels) |
| Shift + click empty map | Add an entrance: pick an existing building to add another door, or type a new name |
| Click an existing node | Connect it to the selected node (click a connected pair again to remove the edge) |
| Drag a node | Move it |
| Right-click a node | Delete it (a building with no entrances disappears) |
| Alt + drag (or middle mouse) | Pan while zoomed in |
| *Add building name...*, *Remove a building...*, *Rename selected building...* | Manage the building list |
| *Auto-connect entrances* | Link every entrance that has no walkway to its nearest waypoint |
| *Set map scale...* | Click two nodes with a known real distance and enter it in meters |
| **Save (Ctrl+S)** | Write `campus_graph.txt` |

The window title shows "unsaved changes" until you save.

## 📏 Real walking distance

Until you calibrate, distances are marked `~` and use a rough default scale. Set the scale once (two far-apart nodes give the best accuracy) and save. It is stored as the `S` line in `campus_graph.txt`.

## 🗄 Data file

`src/campus_graph.txt` is tab-separated, one record per line:

| Line | Meaning |
| --- | --- |
| `S  <meters per pixel>` | Calibrated map scale |
| `P  <building name>` | A building waiting to be placed on the map |
| `N  <id>  <x>  <y>  <building or ->` | A node: an entrance of the named building, or a waypoint (`-`) |
| `E  <id>  <id>` | A walkway between two nodes |
| `E  <id>  <id>  I` | A shortcut through a building, only used when cutting through is allowed |

## 📂 Project structure

```
shortest-path-finder/
├── README.md
└── src/
    ├── CampusNavigator.java   # Window, building pickers, route summary, options
    ├── MapPanel.java          # Map drawing, zoom and pan, route animation, editor
    ├── CampusGraph.java       # Graph, buildings, Dijkstra, load and save
    ├── Node.java              # Node and Edge
    ├── Building.java          # A destination with one or more entrances
    ├── Theme.java             # Dark and light colors
    ├── campus_graph.txt       # Buildings, waypoints and walkways
    └── campus_map.png         # Satellite image of the campus
```

## ⚠️ Known limits

- The walkway network was detected from image colors, so a few links may cut across a roof or lawn. Turn on **Show walkway network** and fix them in the editor.
- Each building has one entrance point, placed near its center, and its shortcuts are generated automatically (up to four links to nearby sidewalks). A cut-through path is therefore an approximation: it passes through the middle of the building rather than through its real doors.
- Until the scale is calibrated, distances and times are estimates.

## 👤 Author

Built by [Henrique Oliveira](https://github.com/henriquerovina).
