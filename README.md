# UWL Campus Navigator 🏛️

A Java Swing application using **Dijkstra's Algorithm** to calculate and visualize the shortest walking paths between buildings at the University of Wisconsin-La Crosse.

### 📍 Purpose
I designed this for **personal use** to optimize my daily commute between classes. As a CS student, I wanted a precise tool to map out the best shortcuts between the **Wing Technology Center** labs, **Centennial Hall** lectures, and the **Student Union**.

### ✨ Key Features
* **Pathfinding Engine:** Real-time shortest path calculation using weighted graphs and Adjacency Lists.
* **Toggle Modes:**
   * **User Mode:** Clean, minimal navigation interface.
   * **Technical Mode:** Press **'T'** to reveal the waypoint network, node labels, and edge connections.
* **Animated UI:** Smooth, segment-based path rendering.
* **Responsive Scaling:** Custom coordinate mapping ensures accuracy across all window sizes.

### 🛠️ Tech Stack
* **Language:** Java
* **Graphics:** Swing & AWT (Graphics2D)
* **Algorithm:** Dijkstra’s

### 🚀 How to Run
Run from the repository root (the app finds `campus_map.png` and `campus_graph.txt` in the root or in `src/`):
```bash
javac src/CampusNavigator.java
java -cp src CampusNavigator
```

### ✏️ Tracing the real walking paths
The walkway network lives in `src/campus_graph.txt`, not in code. Press **'E'** to enter the path editor and trace the sidewalks on the satellite map:

| Action | Result |
|---|---|
| Click empty map | Add a waypoint, connected to the selected node (click along a path to trace it) |
| Shift + click empty map | Add a named building/door |
| Click an existing node | Connect it to the selected node (click a connected pair again to remove the edge) |
| Drag a node | Move it |
| Right-click a node | Delete it |
| **B** | Toggle selected node between building and waypoint |
| **C** | Calibrate scale: click two nodes, enter their real distance in meters |
| **Esc** | Deselect |
| **Ctrl+S** | Save to `campus_graph.txt` |

### 📏 Real walking distance
After choosing a route the app shows the distance in meters and feet plus an estimated walk time (1.4 m/s). Until you calibrate, values are marked `~` and use a rough default scale. To calibrate, press **E**, then **C**, click two nodes whose real distance you know (for example from a map tool), enter it in meters, and press **Ctrl+S**. The scale is saved as the `S` line in `campus_graph.txt`.
