import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.Timer;
import java.io.File;
import java.io.IOException;

// --- Data Structures ---
class Edge {
    public final Node target;
    public final double weight;

    public Edge(Node target, double weight) {
        this.target = target;
        this.weight = weight;
    }
}

class Node implements Comparable<Node> {
    public final String name;
    public int x, y;
    public boolean building;
    public List<Edge> adjacencies = new ArrayList<>();
    public double minDistance = Double.POSITIVE_INFINITY;
    public Node previous;

    public Node(String name, int x, int y, boolean building) {
        this.name = name;
        this.x = x;
        this.y = y;
        this.building = building;
    }

    public void reset() {
        this.minDistance = Double.POSITIVE_INFINITY;
        this.previous = null;
    }

    @Override
    public int compareTo(Node other) {
        return Double.compare(minDistance, other.minDistance);
    }
}

class QueueEntry implements Comparable<QueueEntry> {
    final Node node;
    final double dist;
    QueueEntry(Node node, double dist) { this.node = node; this.dist = dist; }
    @Override public int compareTo(QueueEntry o) { return Double.compare(dist, o.dist); }
}

public class CampusNavigator extends JPanel {
    private List<Node> allNodes = new ArrayList<>();
    private Node startNode = null;
    private Node endNode = null;
    private List<Node> shortestPath = new ArrayList<>();
    private Image mapImage;
    private final Color UWL_MAROON = new Color(128, 0, 0);
    private boolean techMode = false;

    // Path editor state
    private static final String GRAPH_FILE = "campus_graph.txt";
    private boolean editMode = false;
    private Node selected = null;
    private Node dragging = null;
    private boolean dragMoved = false;
    private int nextWaypoint = 1;
    private String status = "";

    // Real-world scale
    private static final double DEFAULT_METERS_PER_PIXEL = 0.45; // rough guess until calibrated
    private static final double WALKING_SPEED_MPS = 1.4;
    private double metersPerPixel = DEFAULT_METERS_PER_PIXEL;
    private boolean calibrated = false;
    private boolean calibrating = false;
    private Node calibA = null;

    // Animation & Scaling Constants
    private double animationProgress = 0.0;
    private Timer animationTimer;
    private final double ORIGINAL_WIDTH = 1366.0;
    private final double ORIGINAL_HEIGHT = 768.0;

    public CampusNavigator() {
        try {
            mapImage = ImageIO.read(locate("campus_map.png"));
        } catch (IOException e) {
            System.err.println("Could not find campus_map.png");
        }

        File graphFile = locate(GRAPH_FILE);
        if (graphFile.exists()) loadGraph(graphFile); else setupGraph();
        refreshWaypointCounter();

        setFocusable(true);
        requestFocusInWindow();

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int k = e.getKeyCode();
                if (k == KeyEvent.VK_T) {
                    techMode = !techMode;
                } else if (k == KeyEvent.VK_E) {
                    editMode = !editMode;
                    selected = null;
                    calibrating = false;
                    if (editMode) techMode = true;
                    status = editMode ? "EDIT MODE" : "";
                } else if (editMode && k == KeyEvent.VK_ESCAPE) {
                    selected = null;
                } else if (editMode && k == KeyEvent.VK_S && e.isControlDown()) {
                    saveGraph(locate(GRAPH_FILE));
                } else if (editMode && k == KeyEvent.VK_C) {
                    calibrating = true;
                    calibA = null;
                    status = "CALIBRATE: click the first of two nodes with a known real distance";
                } else if (editMode && k == KeyEvent.VK_B && selected != null) {
                    selected.building = !selected.building;
                }
                repaint();
            }
        });

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (editMode) { editPress(e); return; }
                Node clicked = findClickedNode(e.getX(), e.getY());
                if (clicked != null) {
                    if (startNode == null || (startNode != null && endNode != null)) {
                        startNode = clicked;
                        endNode = null;
                        shortestPath.clear();
                        resetDistances();
                        animationProgress = 0.0;
                        if (animationTimer != null) animationTimer.stop();
                    } else {
                        endNode = clicked;
                        runDijkstra(startNode);
                        shortestPath = getShortestPathTo(endNode);
                        status = endNode.minDistance == Double.POSITIVE_INFINITY
                                ? "No walkable route between those buildings" : "";
                        if (!status.isEmpty()) shortestPath.clear();
                        else status = routeSummary(endNode.minDistance);

                        animationProgress = 0.0;
                        if (animationTimer != null) animationTimer.stop();
                        animationTimer = new Timer(15, ae -> {
                            animationProgress += 0.02;
                            if (animationProgress >= 1.0) {
                                animationProgress = 1.0;
                                animationTimer.stop();
                            }
                            repaint();
                        });
                        animationTimer.start();
                    }
                    repaint();
                }
            }
        });

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (editMode) editRelease(e);
            }
        });

        addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                if (editMode && dragging != null) {
                    dragging.x = (int) Math.max(0, Math.min(ORIGINAL_WIDTH, e.getX() / (getWidth() / ORIGINAL_WIDTH)));
                    dragging.y = (int) Math.max(0, Math.min(ORIGINAL_HEIGHT, e.getY() / (getHeight() / ORIGINAL_HEIGHT)));
                    dragMoved = true;
                    rebuildWeights();
                    repaint();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setCursor(findClickedNode(e.getX(), e.getY()) != null ?
                        new Cursor(Cursor.HAND_CURSOR) : new Cursor(Cursor.DEFAULT_CURSOR));
            }
        });
    }

    private void resetDistances() {
        for (Node n : allNodes) n.reset();
    }

    private List<Node> getShortestPathTo(Node target) {
        List<Node> path = new ArrayList<>();
        for (Node node = target; node != null; node = node.previous) {
            path.add(node);
        }
        Collections.reverse(path);
        return path;
    }

    private void runDijkstra(Node source) {
        resetDistances();
        source.minDistance = 0;
        PriorityQueue<QueueEntry> queue = new PriorityQueue<>();
        queue.add(new QueueEntry(source, 0));

        while (!queue.isEmpty()) {
            QueueEntry cur = queue.poll();
            Node u = cur.node;
            if (cur.dist > u.minDistance) continue; // stale entry
            for (Edge e : u.adjacencies) {
                double dist = u.minDistance + e.weight;
                if (dist < e.target.minDistance) {
                    e.target.minDistance = dist;
                    e.target.previous = u;
                    queue.add(new QueueEntry(e.target, dist));
                }
            }
        }
    }

    private Node findClickedNode(int mouseX, int mouseY) {
        double scaleX = getWidth() / ORIGINAL_WIDTH;
        double scaleY = getHeight() / ORIGINAL_HEIGHT;
        for (Node n : allNodes) {
            if (!n.building && !editMode) continue;
            if (Math.hypot((n.x * scaleX) - mouseX, (n.y * scaleY) - mouseY) < (editMode ? 12 : 20)) return n;
        }
        return null;
    }

    private String routeSummary(double pixels) {
        double meters = pixels * metersPerPixel;
        long minutes = Math.max(1, Math.round(meters / WALKING_SPEED_MPS / 60.0));
        String approx = calibrated ? "" : "~";
        return String.format("%s%d m (%s%d ft), about %s%d min walk%s", approx, Math.round(meters),
                approx, Math.round(meters * 3.28084), approx, minutes, calibrated ? "" : "  [uncalibrated: E, then C]");
    }

    private void calibrate(Node a, Node b) {
        double pixels = Math.hypot(a.x - b.x, a.y - b.y);
        String in = JOptionPane.showInputDialog(this,
                "Real straight-line distance between \"" + a.name + "\" and \"" + b.name + "\" in meters:");
        requestFocusInWindow();
        try {
            double meters = Double.parseDouble(in.trim());
            if (meters <= 0 || pixels < 1) throw new NumberFormatException();
            metersPerPixel = meters / pixels;
            calibrated = true;
            status = String.format("Scale set: %.3f m/pixel (Ctrl+S to save)", metersPerPixel);
        } catch (NullPointerException | NumberFormatException ex) {
            status = "Calibration cancelled";
        }
    }

    private void removeEdge(Node a, Node b) {
        a.adjacencies.removeIf(e -> e.target == b);
        b.adjacencies.removeIf(e -> e.target == a);
    }

    private boolean connected(Node a, Node b) {
        for (Edge e : a.adjacencies) if (e.target == b) return true;
        return false;
    }

    private void rebuildWeights() {
        for (Node n : allNodes) {
            List<Edge> fresh = new ArrayList<>();
            for (Edge e : n.adjacencies) fresh.add(new Edge(e.target, Math.hypot(n.x - e.target.x, n.y - e.target.y)));
            n.adjacencies = fresh;
        }
    }

    private void addEdge(Node a, Node b) {
        double dist = Math.hypot(a.x - b.x, a.y - b.y);
        a.adjacencies.add(new Edge(b, dist));
        b.adjacencies.add(new Edge(a, dist));
    }

    private void setupGraph() {
        // --- Building Nodes ---
        Node eagleD1 = new Node("Eagle Door 1", 435, 150, true);
        Node eagleD2 = new Node("Eagle Door 2", 400, 105, true);
        Node whitney = new Node("Whitney Center", 345, 240, true);
        Node recD1   = new Node("REC Door 1", 542, 183, true);
        Node recD2   = new Node("REC Door 2", 541, 288, true);
        Node centD1  = new Node("Centennial D1", 593, 502, true);
        Node centD2  = new Node("Centennial D2", 600, 601, true);
        Node centD3  = new Node("Centennial D3", 688, 567, true);
        Node unionD1 = new Node("Union Door 1", 811, 275, true);
        Node unionD2 = new Node("Union Door 2", 894, 217, true);
        Node unionD3 = new Node("Union Door 3", 855, 177, true);
        Node soccer  = new Node("Soccer Bldg", 1128, 150, true);
        Node vet1    = new Node("Veterans Ent 1", 1067, 252, true);
        Node vet2    = new Node("Veterans Ent 2", 1068, 404, true);
        Node hetzel  = new Node("Hetzel Fieldhouse", 1258, 407, true);
        Node wing    = new Node("Wing Tech", 752, 702, true);

        // --- Waypoints ---
        Node w1 = new Node("w1", 374, 173, false);   Node w2 = new Node("w2", 375, 307, false);
        Node w3 = new Node("w3", 394, 400, false);   Node w4 = new Node("w4", 541, 475, false);
        Node w5 = new Node("w5", 545, 630, false);   Node w6 = new Node("w6", 734, 633, false);
        Node w7 = new Node("w7", 940, 629, false);   Node w8 = new Node("w8", 919, 481, false);
        Node w9 = new Node("w9", 715, 484, false);   Node w10 = new Node("w10", 911, 316, false);
        Node w11 = new Node("w11", 718, 310, false); Node w12 = new Node("w12", 545, 309, false);
        Node w13 = new Node("w13", 912, 172, false); Node w14 = new Node("w14", 773, 176, false);
        Node w15 = new Node("w15", 538, 180, false);

        allNodes.addAll(Arrays.asList(eagleD1, eagleD2, whitney, recD1, recD2, centD1, centD2, centD3,
                unionD1, unionD2, unionD3, soccer, vet1, vet2, hetzel, wing,
                w1, w2, w3, w4, w5, w6, w7, w8, w9, w10, w11, w12, w13, w14, w15));

        // --- Connections ---
        addEdge(w10, unionD2); addEdge(unionD1, unionD2); addEdge(w14, unionD3); addEdge(w12, w2);
        addEdge(soccer, vet1); addEdge(w8, w9); addEdge(w9, w4); addEdge(w8, w10);
        addEdge(w11, unionD1); addEdge(w1, whitney); addEdge(w1, eagleD2);
        addEdge(eagleD1, recD1); addEdge(eagleD1, eagleD2); addEdge(w12, w4);
        addEdge(w11, w9); addEdge(w9, centD3); addEdge(centD2, w6); addEdge(vet1, unionD2);
        addEdge(unionD3, unionD1); addEdge(unionD3, unionD2); addEdge(w10, vet2); addEdge(w8, hetzel);
        addEdge(centD1, centD2); addEdge(centD2, centD3); addEdge(centD3, centD1);
        addEdge(eagleD1, w1); addEdge(whitney, w2); addEdge(recD1, w15); addEdge(recD2, w12);
        addEdge(centD1, w4); addEdge(centD2, w5); addEdge(unionD1, w10); addEdge(unionD2, w13);
        addEdge(soccer, w13); addEdge(vet2, w8); addEdge(wing, w6);
        addEdge(w1, w2); addEdge(w2, w3); addEdge(w3, w4); addEdge(w4, w5);
        addEdge(w5, w6); addEdge(w6, w7); addEdge(w7, w8); addEdge(w10, w11);
        addEdge(w11, w12); addEdge(w12, w15); addEdge(w15, w1); addEdge(w13, w14); addEdge(w14, w15);

        // Campus Shortcuts
        addEdge(w6, w9);
        addEdge(w6, centD3);
    }

    // --- Path editor ---
    private void editPress(MouseEvent e) {
        Node hit = findClickedNode(e.getX(), e.getY());
        if (calibrating) {
            if (hit == null) return;
            if (calibA == null) {
                calibA = hit;
                status = "CALIBRATE: click the second node";
            } else if (hit != calibA) {
                calibrating = false;
                Node first = calibA;
                calibA = null;
                calibrate(first, hit);
            }
            repaint();
            return;
        }
        double scaleX = getWidth() / ORIGINAL_WIDTH, scaleY = getHeight() / ORIGINAL_HEIGHT;

        if (SwingUtilities.isRightMouseButton(e)) {
            if (hit != null) {
                for (Node n : new ArrayList<>(allNodes)) removeEdge(n, hit);
                allNodes.remove(hit);
                if (selected == hit) selected = null;
            }
            repaint();
            return;
        }

        if (hit != null) {
            dragging = hit;
            dragMoved = false;
            pendingClick = hit;
        } else {
            int ox = (int) (e.getX() / scaleX), oy = (int) (e.getY() / scaleY);
            Node created;
            if (e.isShiftDown()) {
                String name = JOptionPane.showInputDialog(this, "Building / door name:");
                requestFocusInWindow();
                if (name == null || name.trim().isEmpty()) return;
                created = new Node(name.trim(), ox, oy, true);
            } else {
                created = new Node("w" + (nextWaypoint++), ox, oy, false);
            }
            allNodes.add(created);
            if (selected != null) addEdge(selected, created);
            selected = created;
        }
        repaint();
    }

    private Node pendingClick = null;

    private void editRelease(MouseEvent e) {
        if (dragging != null && !dragMoved && pendingClick == dragging) {
            // plain click on a node: connect/disconnect from the selected node, then select it
            if (selected != null && selected != dragging) {
                if (connected(selected, dragging)) removeEdge(selected, dragging);
                else addEdge(selected, dragging);
            }
            selected = dragging;
        }
        dragging = null;
        pendingClick = null;
        repaint();
    }

    private void refreshWaypointCounter() {
        nextWaypoint = 1;
        for (Node n : allNodes) {
            if (n.name.matches("w\\d+")) nextWaypoint = Math.max(nextWaypoint, Integer.parseInt(n.name.substring(1)) + 1);
        }
    }

    private static File locate(String name) {
        File f = new File(name);
        if (f.exists()) return f;
        File inSrc = new File("src", name);
        return inSrc.exists() ? inSrc : f;
    }

    // File format (tab separated):  N<TAB>name<TAB>x<TAB>y<TAB>B|W   and   E<TAB>nameA<TAB>nameB
    private void saveGraph(File file) {
        try (java.io.PrintWriter out = new java.io.PrintWriter(file, "UTF-8")) {
            if (calibrated) out.println("S\t" + metersPerPixel);
            for (Node n : allNodes) out.println("N\t" + n.name + "\t" + n.x + "\t" + n.y + "\t" + (n.building ? "B" : "W"));
            Set<String> seen = new HashSet<>();
            for (Node n : allNodes) for (Edge e : n.adjacencies) {
                String key = n.name.compareTo(e.target.name) < 0 ? n.name + "\t" + e.target.name : e.target.name + "\t" + n.name;
                if (seen.add(key)) out.println("E\t" + key);
            }
            status = "Saved " + file.getPath();
        } catch (IOException ex) {
            status = "Save failed: " + ex.getMessage();
        }
    }

    private void loadGraph(File file) {
        allNodes.clear();
        Map<String, Node> byName = new HashMap<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(file.toPath())) {
                String[] p = line.split("\t");
                if (p[0].equals("N") && p.length >= 5) {
                    Node n = new Node(p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]), p[4].equals("B"));
                    allNodes.add(n);
                    byName.put(n.name, n);
                } else if (p[0].equals("S") && p.length >= 2) {
                    metersPerPixel = Double.parseDouble(p[1]);
                    calibrated = true;
                } else if (p[0].equals("E") && p.length >= 3) {
                    Node a = byName.get(p[1]), b = byName.get(p[2]);
                    if (a != null && b != null) addEdge(a, b);
                }
            }
        } catch (IOException | NumberFormatException ex) {
            System.err.println("Could not read " + file + ": " + ex.getMessage());
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2d = (Graphics2D) g;
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        if (mapImage != null) g2d.drawImage(mapImage, 0, 0, getWidth(), getHeight(), this);

        double scaleX = getWidth() / ORIGINAL_WIDTH;
        double scaleY = getHeight() / ORIGINAL_HEIGHT;

        // --- 1. NETWORK CONNECTIONS ---
        if (techMode) {
            g2d.setStroke(new BasicStroke(1));
            g2d.setColor(new Color(0, 255, 255, 150));
        } else {
            g2d.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{5}, 0));
            g2d.setColor(new Color(255, 255, 255, 30));
        }

        for (Node n : allNodes) {
            for (Edge e : n.adjacencies) {
                g2d.drawLine((int)(n.x * scaleX), (int)(n.y * scaleY),
                        (int)(e.target.x * scaleX), (int)(e.target.y * scaleY));
            }
        }

        // --- 2. THE PATH ---
        if (shortestPath.size() > 1) {
            g2d.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2d.setColor(new Color(255, 50, 50));
            drawAnimatedPath(g2d, scaleX, scaleY);
        }

        // --- 3. NODES & LABELS ---
        for (Node n : allNodes) {
            boolean isWaypoint = !n.building;
            if (isWaypoint && !techMode && !editMode) continue;

            int sx = (int)(n.x * scaleX), sy = (int)(n.y * scaleY);

            if (isWaypoint) {
                g2d.setColor(Color.YELLOW);
                g2d.fillOval(sx - 3, sy - 3, 6, 6);
                g2d.setColor(Color.CYAN);
                g2d.setFont(new Font("SansSerif", Font.PLAIN, 10));
                g2d.drawString(n.name, sx + 8, sy + 3);
            } else {
                if (n == startNode) g2d.setColor(Color.GREEN);
                else if (n == endNode) g2d.setColor(Color.RED);
                else g2d.setColor(UWL_MAROON);

                g2d.fillOval(sx - 6, sy - 6, 12, 12);
                g2d.setColor(Color.WHITE);
                g2d.setFont(new Font("SansSerif", Font.BOLD, 12));
                g2d.drawString(n.name, sx + 12, sy + 5);
            }
        }

        // --- 4. DEBUG / EDIT OVERLAY ---
        if (editMode && selected != null) {
            g2d.setColor(Color.MAGENTA);
            g2d.setStroke(new BasicStroke(2));
            g2d.drawOval((int)(selected.x * scaleX) - 9, (int)(selected.y * scaleY) - 9, 18, 18);
        }
        if (techMode || editMode || !status.isEmpty()) {
            g2d.setFont(new Font("SansSerif", Font.BOLD, 12));
            String text = editMode
                    ? "EDIT: click=add/connect  drag=move  right-click=delete  Shift+click=building  B=toggle type  C=set scale  Ctrl+S=save  Esc=deselect  E=exit"
                    : techMode ? "DEBUG MODE: ACTIVE" : "";
            if (!status.isEmpty()) text += (text.isEmpty() ? "" : "   |   ") + status;
            g2d.setColor(Color.BLACK);
            g2d.fillRect(10, 10, g2d.getFontMetrics().stringWidth(text) + 20, 26);
            g2d.setColor(editMode ? Color.ORANGE : Color.CYAN);
            g2d.drawString(text, 20, 28);
        }
    }

    private void drawAnimatedPath(Graphics2D g2d, double scaleX, double scaleY) {
        int numSegments = shortestPath.size() - 1;
        double currentTarget = animationProgress * numSegments;
        for (int i = 0; i < numSegments; i++) {
            Node u = shortestPath.get(i), v = shortestPath.get(i + 1);
            int x1 = (int)(u.x * scaleX), y1 = (int)(u.y * scaleY);
            int x2 = (int)(v.x * scaleX), y2 = (int)(v.y * scaleY);
            if (i < (int)currentTarget) {
                g2d.drawLine(x1, y1, x2, y2);
            } else if (i == (int)currentTarget) {
                double segProg = currentTarget - i;
                g2d.drawLine(x1, y1, (int)(x1+(x2-x1)*segProg), (int)(y1+(y2-y1)*segProg));
            }
        }
    }

    public static void main(String[] args) {
        JFrame f = new JFrame("UWL Campus Navigator");
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        f.add(new CampusNavigator());
        f.setSize(1400, 900);
        f.setLocationRelativeTo(null);
        f.setVisible(true);
    }
}