# UWL Campus Navigator 🏛️

A Java Swing application using **Dijkstra's Algorithm** to calculate and visualize the shortest walking paths between buildings at the University of Wisconsin-La Crosse.

### 📍 Purpose
I designed this for **personal use** to optimize my daily commute between classes. As a CS student, I wanted a precise tool to map out the best shortcuts between the **Wing Technology Center** labs, **Centennial Hall** lectures, and the **Student Union**.

### ✨ Key Features
* **Pick your route:** choose *I'm at* and *I want to go to* from the building lists (or click two buildings on the map). Dijkstra's algorithm finds the shortest walk.
* **Best door chosen for you:** every building has one or more entrances. The search starts from all entrances of the start building at once and picks the nearest entrance of the destination.
* **Real distance and time:** meters, feet and an estimated walk time (1.4 m/s) once the map scale is calibrated.
* **Walkway editor:** trace the real sidewalks on the satellite map, add buildings and entrances, rename buildings, all saved to `src/campus_graph.txt`.
* **Animated route** drawn on an aspect-ratio-correct map.

### 🛠️ Tech Stack
* **Language:** Java, Swing & AWT (Graphics2D)
* **Algorithm:** Dijkstra's (multi-source, priority queue)

### 🧱 Code layout
| File | Role |
|---|---|
| `CampusNavigator.java` | Window, building pickers, route summary |
| `MapPanel.java` | Map drawing, route animation, path editor |
| `CampusGraph.java` | Graph, buildings, Dijkstra, load/save |
| `Node.java`, `Building.java` | Data classes |

### 🚀 How to Run
Run from the repository root (the app finds `campus_map.png` and `campus_graph.txt` in the root or in `src/`):
```bash
javac src/*.java
java -cp src CampusNavigator
```

### ✏️ Adding buildings and tracing walkways
Click **Edit walkways and buildings**, then:

| Action | Result |
|---|---|
| Click empty map | Add a waypoint, connected to the selected node (click along a path to trace it) |
| Pick a name in **Buildings to place**, then click the map | Place that building's entrance (the name leaves the list; Esc cancels) |
| Shift + click empty map | Add a building entrance: pick an existing building to add another door, or type a new name |
| Click an existing node | Connect it to the selected node (click a connected pair again to remove the edge) |
| Drag a node | Move it |
| Right-click a node | Delete it (a building with no entrances disappears) |
| **Esc** | Deselect |
| *Add building name...* | Add a name to the **Buildings to place** list |
| *Remove a building...* | Delete a building (and its entrances) or an unplaced name |
| *Rename selected building...* | Rename the building of the selected entrance |
| *Set map scale...* | Click two nodes with a known real distance and enter it in meters |
| **Save (Ctrl+S)** | Write `campus_graph.txt` |

Buildings not yet on the map are listed in `campus_graph.txt` as `P` lines and appear in the **Buildings to place** list. Names such as "Eagle Hall" and "Student Union" were derived from the original door labels and can be renamed in the editor.

### 📏 Real walking distance
Until you calibrate, distances are marked `~` and use a rough default scale. Set the scale once (two far-apart nodes give the best accuracy) and save; it is stored as the `S` line in `campus_graph.txt`.
