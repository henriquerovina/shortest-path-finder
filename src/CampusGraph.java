import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/**
 * The walkway network, the buildings on it, the map scale, and the routing.
 *
 * Data file (tab separated, one record per line):
 *   S  metersPerPixel
 *   N  nodeId  x  y  buildingName-or-"-"
 *   E  nodeIdA  nodeIdB
 * Older files whose node lines end in B/W (building/waypoint) are migrated on load.
 */
class CampusGraph {
    static final double WIDTH = 1366, HEIGHT = 768;   // coordinate space of the map image
    static final double DEFAULT_METERS_PER_PIXEL = 0.45; // rough guess until calibrated
    static final double WALKING_SPEED_MPS = 1.4;

    final List<Node> nodes = new ArrayList<>();
    private final Map<String, Building> buildings = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    /** Building names waiting to be placed on the map (saved as P lines). */
    final List<String> pending = new ArrayList<>();
    /** When false (the default) routes stay on sidewalks; when true they may cut through buildings. */
    boolean allowShortcuts = false;
    double metersPerPixel = DEFAULT_METERS_PER_PIXEL;
    boolean calibrated = false;

    // ---------------------------------------------------------------- model

    Collection<Building> buildings() {
        return buildings.values();
    }

    Building findBuilding(String name) {
        return buildings.get(name);
    }

    /** Adds a name to the "to place" list. False if it is empty or already a building or listed. */
    boolean addPending(String name) {
        name = name.trim();
        if (name.isEmpty() || buildings.containsKey(name)) return false;
        for (String p : pending) if (p.equalsIgnoreCase(name)) return false;
        pending.add(name);
        pending.sort(String.CASE_INSENSITIVE_ORDER);
        return true;
    }

    /** Every building name, placed or still waiting to be placed, A to Z. */
    List<String> allNames() {
        List<String> names = new ArrayList<>();
        for (Building b : buildings.values()) names.add(b.name);
        names.addAll(pending);
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** Removes a placed building (with its entrances) or an unplaced name. Returns what it removed. */
    boolean removeByName(String name) {
        boolean removed = pending.removeIf(p -> p.equalsIgnoreCase(name));
        Building b = buildings.get(name);
        if (b != null) {
            for (Node n : new ArrayList<>(b.entrances)) removeNode(n);
            buildings.remove(name);
            removed = true;
        }
        return removed;
    }

    Building buildingOrNew(String name) {
        Building b = buildings.get(name);
        if (b == null) {
            b = new Building(name);
            buildings.put(name, b);
        }
        pending.removeIf(p -> p.equalsIgnoreCase(name));
        return b;
    }

    boolean renameBuilding(Building b, String newName) {
        newName = newName.trim();
        if (newName.isEmpty()) return false;
        Building clash = buildings.get(newName);
        if (clash != null && clash != b) return false;
        buildings.remove(b.name);
        b.name = newName;
        buildings.put(newName, b);
        return true;
    }

    private String uniqueId(String base) {
        Set<String> used = new HashSet<>();
        for (Node n : nodes) used.add(n.name);
        if (!used.contains(base)) return base;
        for (int i = 2; ; i++) if (!used.contains(base + " " + i)) return base + " " + i;
    }

    Node addWaypoint(int x, int y) {
        int max = 0;
        for (Node n : nodes) {
            if (n.name.matches("w\\d+")) max = Math.max(max, Integer.parseInt(n.name.substring(1)));
        }
        Node n = new Node("w" + (max + 1), x, y);
        nodes.add(n);
        return n;
    }

    Node addEntrance(Building b, int x, int y) {
        Node n = new Node(uniqueId(b.name + " entrance " + (b.entrances.size() + 1)), x, y);
        n.building = b;
        b.entrances.add(n);
        nodes.add(n);
        return n;
    }

    boolean isConnected(Node a, Node b) {
        for (Edge e : a.adjacencies) if (e.target == b) return true;
        return false;
    }

    void connect(Node a, Node b) {
        connect(a, b, false);
    }

    void connect(Node a, Node b, boolean indoor) {
        if (a == b || isConnected(a, b)) return;
        double w = Math.hypot(a.x - b.x, a.y - b.y);
        a.adjacencies.add(new Edge(b, w, indoor));
        b.adjacencies.add(new Edge(a, w, indoor));
    }

    void disconnect(Node a, Node b) {
        a.adjacencies.removeIf(e -> e.target == b);
        b.adjacencies.removeIf(e -> e.target == a);
    }

    /** Removes a node; a building left without entrances disappears too. */
    void removeNode(Node n) {
        for (Node other : new ArrayList<>(nodes)) disconnect(other, n);
        nodes.remove(n);
        if (n.building != null) {
            n.building.entrances.remove(n);
            if (n.building.entrances.isEmpty()) buildings.remove(n.building.name);
        }
    }

    private static boolean touchesWaypoint(Node n) {
        for (Edge e : n.adjacencies) if (!e.target.isEntrance()) return true;
        return false;
    }

    /**
     * Links every entrance that has no edge to a waypoint to its nearest waypoint (straight-line
     * distance). Existing edges are never changed. Returns how many entrances were connected.
     */
    int autoConnectEntrances() {
        int connected = 0;
        for (Node n : nodes) {
            if (!n.isEntrance() || touchesWaypoint(n)) continue;
            Node best = null;
            double bestDist = Double.POSITIVE_INFINITY;
            for (Node w : nodes) {
                if (w.isEntrance()) continue;
                double d = Math.hypot(n.x - w.x, n.y - w.y);
                if (d < bestDist) { bestDist = d; best = w; }
            }
            if (best != null) {
                connect(n, best);
                connected++;
            }
        }
        return connected;
    }

    /** Call after nodes were moved. */
    void rebuildWeights() {
        for (Node n : nodes) {
            List<Edge> fresh = new ArrayList<>();
            for (Edge e : n.adjacencies) fresh.add(new Edge(e.target, Math.hypot(n.x - e.target.x, n.y - e.target.y), e.indoor));
            n.adjacencies = fresh;
        }
    }

    // -------------------------------------------------------------- routing

    static class Route {
        final List<Node> path;
        final double pixels;

        Route(List<Node> path, double pixels) {
            this.path = path;
            this.pixels = pixels;
        }

        Node start() { return path.get(0); }
        Node end() { return path.get(path.size() - 1); }
    }

    private static class Entry implements Comparable<Entry> {
        final Node node;
        final double dist;

        Entry(Node node, double dist) { this.node = node; this.dist = dist; }

        @Override public int compareTo(Entry o) { return Double.compare(dist, o.dist); }
    }

    /**
     * Dijkstra from every entrance of {@code from} at once (distance 0), so the search finds the
     * best door to leave by and the best door to arrive at. Returns null when no route exists.
     */
    Route route(Building from, Building to) {
        for (Node n : nodes) {
            n.dist = Double.POSITIVE_INFINITY;
            n.prev = null;
        }
        PriorityQueue<Entry> queue = new PriorityQueue<>();
        for (Node n : from.entrances) {
            n.dist = 0;
            queue.add(new Entry(n, 0));
        }
        while (!queue.isEmpty()) {
            Entry cur = queue.poll();
            if (cur.dist > cur.node.dist) continue; // stale entry
            for (Edge e : cur.node.adjacencies) {
                if (e.indoor && !allowShortcuts) continue;
                double d = cur.node.dist + e.weight;
                if (d < e.target.dist) {
                    e.target.dist = d;
                    e.target.prev = cur.node;
                    queue.add(new Entry(e.target, d));
                }
            }
        }
        Node best = null;
        for (Node n : to.entrances) if (best == null || n.dist < best.dist) best = n;
        if (best == null || best.dist == Double.POSITIVE_INFINITY) return null;

        LinkedList<Node> path = new LinkedList<>();
        for (Node n = best; n != null; n = n.prev) path.addFirst(n);
        return new Route(new ArrayList<>(path), best.dist);
    }

    double meters(double pixels) {
        return pixels * metersPerPixel;
    }

    long walkMinutes(double pixels) {
        return Math.max(1, Math.round(meters(pixels) / WALKING_SPEED_MPS / 60.0));
    }

    // ------------------------------------------------------------------- IO

    static File locate(String name) {
        File f = new File(name);
        if (f.exists()) return f;
        File inSrc = new File("src", name);
        return inSrc.exists() ? inSrc : f;
    }

    void save(File file) throws IOException {
        try (PrintWriter out = new PrintWriter(file, "UTF-8")) {
            if (calibrated) out.println("S\t" + metersPerPixel);
            for (String name : pending) {
                if (!buildings.containsKey(name)) out.println("P\t" + name);
            }
            for (Node n : nodes) {
                out.println("N\t" + n.name + "\t" + n.x + "\t" + n.y + "\t" + (n.building == null ? "-" : n.building.name));
            }
            Set<String> seen = new HashSet<>();
            for (Node n : nodes) {
                for (Edge e : n.adjacencies) {
                    String a = n.name, b = e.target.name;
                    String key = a.compareTo(b) < 0 ? a + "\t" + b : b + "\t" + a;
                    if (seen.add(key)) out.println("E\t" + key + (e.indoor ? "\tI" : ""));
                }
            }
        }
    }

    static CampusGraph load(File file) throws IOException {
        CampusGraph g = new CampusGraph();
        Map<String, Node> byId = new HashMap<>();
        for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            String[] p = line.split("\t");
            try {
                switch (p[0]) {
                    case "S":
                        g.metersPerPixel = Double.parseDouble(p[1]);
                        g.calibrated = true;
                        break;
                    case "N": {
                        Node n = new Node(p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                        String tag = p.length > 4 ? p[4] : "-";
                        String buildingName = tag.equals("-") || tag.equals("W") ? null
                                : tag.equals("B") ? legacyBuildingName(n.name) : tag;
                        if (buildingName != null) {
                            n.building = g.buildingOrNew(buildingName);
                            n.building.entrances.add(n);
                        }
                        g.nodes.add(n);
                        byId.put(n.name, n);
                        break;
                    }
                    case "P":
                        g.pending.add(p[1]);
                        break;
                    case "E": {
                        Node a = byId.get(p[1]), b = byId.get(p[2]);
                        if (a != null && b != null) g.connect(a, b, p.length > 3 && p[3].equals("I"));
                        break;
                    }
                    default:
                        break; // blank or unknown line
                }
            } catch (RuntimeException ex) {
                throw new IOException("Bad line in " + file + ": " + line, ex);
            }
        }
        return g;
    }

    /** Groups the old per-door nodes ("Eagle Door 1", "Centennial D2", ...) into buildings. */
    static String legacyBuildingName(String nodeName) {
        String base = nodeName.replaceAll("\\s+(Door|D|Ent)\\s*\\d+$", "");
        switch (base) {
            case "Eagle": return "Eagle Hall";
            case "Centennial": return "Centennial Hall";
            case "Union": return "Student Union";
            case "Veterans": return "Roger Harring Stadium";
            case "Wing Tech": return "Wing Technology Center";
            default: return base;
        }
    }
}
