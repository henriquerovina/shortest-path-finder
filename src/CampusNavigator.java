import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;

/** UWL Campus Navigator: pick where you are and where you're going; the app finds the shortest walk. */
public class CampusNavigator extends JFrame implements MapPanel.Host {
    private static final String GRAPH_FILE = "campus_graph.txt";
    private static final String PLACEHOLDER = "Choose a building...";

    private final CampusGraph graph;
    private final MapPanel map;
    private final JComboBox<Object> fromBox = new JComboBox<>();
    private final JComboBox<Object> toBox = new JComboBox<>();
    private final JLabel result = new JLabel();
    private final JLabel statusLabel = new JLabel(" ");
    private final JPanel editTools = new JPanel();
    private final DefaultListModel<String> pendingModel = new DefaultListModel<>();
    private final JList<String> pendingList = new JList<>(pendingModel);
    private boolean refreshing = false;
    private boolean dirty = false;

    CampusNavigator(CampusGraph graph) {
        super("UWL Campus Navigator");
        this.graph = graph;
        this.map = new MapPanel(graph, this);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (confirmDiscard()) dispose();
            }
        });

        setLayout(new BorderLayout());
        add(buildSidePanel(), BorderLayout.WEST);
        add(map, BorderLayout.CENTER);

        getRootPane().registerKeyboardAction(e -> map.deselect(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> saveGraph(),
                KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);

        ItemListener onChange = e -> {
            if (!refreshing && e.getStateChange() == ItemEvent.SELECTED) updateRoute(true);
        };
        fromBox.addItemListener(onChange);
        toBox.addItemListener(onChange);

        refreshBuildingLists();
        updateRoute(false);
        status("Loaded " + graph.buildings().size() + " buildings and " + graph.pending.size()
                + " to place from <b>" + CampusGraph.locate(GRAPH_FILE).getAbsolutePath() + "</b>");
        setSize(1500, 860);
        setLocationRelativeTo(null);
    }

    // ------------------------------------------------------------------- UI

    private JPanel buildSidePanel() {
        JPanel side = new JPanel();
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        side.setPreferredSize(new Dimension(300, 0));

        JLabel title = new JLabel("UWL Campus Navigator");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
        add(side, title);
        side.add(Box.createVerticalStrut(14));

        add(side, new JLabel("I'm at"));
        add(side, fromBox);
        side.add(Box.createVerticalStrut(8));

        JButton swap = new JButton("Swap  \u21C5");
        swap.addActionListener(e -> swapSelection());
        add(side, swap);
        side.add(Box.createVerticalStrut(8));

        add(side, new JLabel("I want to go to"));
        add(side, toBox);
        side.add(Box.createVerticalStrut(16));

        result.setVerticalAlignment(SwingConstants.TOP);
        result.setPreferredSize(new Dimension(250, 150));
        result.setMaximumSize(new Dimension(250, 170));
        add(side, result);
        side.add(Box.createVerticalStrut(8));

        JCheckBox network = new JCheckBox("Show walkway network");
        network.addActionListener(e -> map.setShowNetwork(network.isSelected()));
        add(side, network);
        side.add(Box.createVerticalStrut(8));

        JToggleButton edit = new JToggleButton("Edit walkways and buildings");
        edit.addActionListener(e -> {
            map.setEditMode(edit.isSelected());
            editTools.setVisible(edit.isSelected());
            status(edit.isSelected() ? "Edit mode on." : "Edit mode off.");
        });
        add(side, edit);

        editTools.setLayout(new BoxLayout(editTools, BoxLayout.Y_AXIS));
        editTools.setAlignmentX(Component.LEFT_ALIGNMENT);
        editTools.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        JLabel toPlace = new JLabel("Buildings to place (pick one, then click the map):");
        toPlace.setAlignmentX(Component.LEFT_ALIGNMENT);
        editTools.add(toPlace);
        pendingList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pendingList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !refreshing) map.setPlacing(pendingList.getSelectedValue());
        });
        JScrollPane pendingScroll = new JScrollPane(pendingList);
        pendingScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        pendingScroll.setPreferredSize(new Dimension(250, 170));
        pendingScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 170));
        editTools.add(pendingScroll);
        editTools.add(Box.createVerticalStrut(6));

        JButton addName = new JButton("Add building name...");
        addName.addActionListener(e -> addBuildingName());
        JButton remove = new JButton("Remove a building...");
        remove.addActionListener(e -> removeBuilding());
        JButton rename = new JButton("Rename selected building...");
        rename.addActionListener(e -> renameSelectedBuilding());
        JButton calibrate = new JButton("Set map scale...");
        calibrate.addActionListener(e -> map.startCalibration());
        JButton save = new JButton("Save  (Ctrl+S)");
        save.addActionListener(e -> saveGraph());
        for (JButton b : new JButton[]{addName, remove, rename, calibrate, save}) {
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            editTools.add(b);
            editTools.add(Box.createVerticalStrut(4));
        }
        editTools.setVisible(false);
        side.add(editTools);

        side.add(Box.createVerticalGlue());
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel.setForeground(Color.DARK_GRAY);
        side.add(statusLabel);
        return side;
    }

    private static void add(JPanel panel, JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (c instanceof JComboBox) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        panel.add(c);
    }

    // ---------------------------------------------------------- route logic

    private Building chosen(JComboBox<Object> box) {
        return box.getSelectedItem() instanceof Building ? (Building) box.getSelectedItem() : null;
    }

    private void refreshBuildingLists() {
        Building keepFrom = chosen(fromBox), keepTo = chosen(toBox);
        refreshing = true;
        for (JComboBox<Object> box : java.util.List.of(fromBox, toBox)) {
            DefaultComboBoxModel<Object> model = new DefaultComboBoxModel<>();
            model.addElement(PLACEHOLDER);
            for (Building b : graph.buildings()) model.addElement(b);
            box.setModel(model);
        }
        String keepPending = pendingList.getSelectedValue();
        pendingModel.clear();
        for (String name : graph.pending) pendingModel.addElement(name);
        if (keepPending != null && pendingModel.contains(keepPending)) pendingList.setSelectedValue(keepPending, true);
        fromBox.setSelectedItem(graph.buildings().contains(keepFrom) ? keepFrom : PLACEHOLDER);
        toBox.setSelectedItem(graph.buildings().contains(keepTo) ? keepTo : PLACEHOLDER);
        refreshing = false;
    }

    private void swapSelection() {
        Object a = fromBox.getSelectedItem(), b = toBox.getSelectedItem();
        refreshing = true;
        fromBox.setSelectedItem(b);
        toBox.setSelectedItem(a);
        refreshing = false;
        updateRoute(true);
    }

    private void updateRoute(boolean animate) {
        Building a = chosen(fromBox), b = chosen(toBox);
        map.setSelection(a, b);
        if (a == null || b == null) {
            map.setRoute(null, false);
            show("Choose where you are and where you want to go, or click two buildings on the map.");
        } else if (a == b) {
            map.setRoute(null, false);
            show("You're already at " + a.name + ".");
        } else {
            CampusGraph.Route r = graph.route(a, b);
            map.setRoute(r, animate);
            if (r == null) {
                show("<b>No walkable route</b> from " + a.name + " to " + b.name
                        + ".<br>Use \"Edit walkways\" to connect them.");
            } else {
                double m = graph.meters(r.pixels);
                String approx = graph.calibrated ? "" : "~";
                show(String.format("<b>%s%d m</b> (%s%d ft)<br>About <b>%s%d min</b> walk<br><br>Leave from: %s<br>Arrive at: %s%s",
                        approx, Math.round(m), approx, Math.round(m * 3.28084), approx, graph.walkMinutes(r.pixels),
                        doorLabel(r.start()), doorLabel(r.end()),
                        graph.calibrated ? "" : "<br><br><i>Map scale not calibrated yet, distances are rough.</i>"));
            }
        }
    }

    /** "Centennial Hall (entrance 2 of 3)", or just the building name when it has one entrance. */
    private static String doorLabel(Node n) {
        Building b = n.building;
        if (b == null) return n.name;
        int count = b.entrances.size();
        return count == 1 ? b.name : b.name + " (entrance " + (b.entrances.indexOf(n) + 1) + " of " + count + ")";
    }

    private void show(String html) {
        result.setText("<html><div style='width:225px'>" + html + "</div></html>");
    }

    // ------------------------------------------------- MapPanel.Host methods

    @Override public void buildingClicked(Building b) {
        // first click sets the start; each later click sets the destination (a third click starts over)
        if (chosen(fromBox) == null || chosen(toBox) != null) {
            refreshing = true;
            fromBox.setSelectedItem(b);
            toBox.setSelectedItem(PLACEHOLDER);
            refreshing = false;
            updateRoute(false);
        } else {
            toBox.setSelectedItem(b); // triggers updateRoute(true)
        }
    }

    @Override public void placementDone() {
        refreshing = true;
        pendingList.clearSelection();
        refreshing = false;
    }

    @Override public void structureChanged() {
        dirty = true;
        refreshBuildingLists();
        updateRoute(false);
    }

    @Override public void geometryChanged() {
        dirty = true;
        updateRoute(false);
    }

    @Override public void status(String message) {
        statusLabel.setText("<html>" + message + "</html>");
    }

    // ------------------------------------------------------------- editing

    private void addBuildingName() {
        String name = JOptionPane.showInputDialog(this, "Name of the building to add to the list:");
        if (name == null) return;
        if (graph.addPending(name)) {
            structureChanged();
            status("Added <b>" + name.trim() + "</b> to the list. Pick it there, then click the map.");
        } else {
            status("That name is empty or already exists.");
        }
    }

    private void removeBuilding() {
        JComboBox<String> names = new JComboBox<>(graph.allNames().toArray(new String[0]));
        int answer = JOptionPane.showConfirmDialog(this, new Object[]{"Remove which building?", names},
                "Remove building", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        String name = (String) names.getSelectedItem();
        if (answer != JOptionPane.OK_OPTION || name == null) return;
        Building placed = graph.findBuilding(name);
        if (placed != null) {
            int sure = JOptionPane.showConfirmDialog(this, "\"" + name + "\" is placed on the map with "
                    + placed.entrances.size() + " entrance(s). Remove it from the map too?",
                    "Remove building", JOptionPane.YES_NO_OPTION);
            if (sure != JOptionPane.YES_OPTION) return;
        }
        graph.removeByName(name);
        structureChanged();
        status("Removed <b>" + name + "</b>.");
    }

    private void renameSelectedBuilding() {
        Building b = map.selectedBuilding();
        if (b == null) {
            status("Select one of the building's entrances first (click it).");
            return;
        }
        String name = JOptionPane.showInputDialog(this, "New name for \"" + b.name + "\":", b.name);
        if (name == null) return;
        if (graph.renameBuilding(b, name)) {
            structureChanged();
            status("Renamed to " + b.name + ".");
        } else {
            status("That name is empty or already used.");
        }
    }

    private void saveGraph() {
        File file = CampusGraph.locate(GRAPH_FILE);
        try {
            graph.save(file);
            dirty = false;
            status("Saved " + file.getPath());
        } catch (IOException ex) {
            status("Save failed: " + ex.getMessage());
        }
    }

    private boolean confirmDiscard() {
        if (!dirty) return true;
        int answer = JOptionPane.showConfirmDialog(this, "Save your changes to the walkway data first?",
                "Unsaved changes", JOptionPane.YES_NO_CANCEL_OPTION);
        if (answer == JOptionPane.CANCEL_OPTION || answer == JOptionPane.CLOSED_OPTION) return false;
        if (answer == JOptionPane.YES_OPTION) saveGraph();
        return true;
    }

    // ----------------------------------------------------------------- main

    private static CampusGraph loadGraph() {
        File file = CampusGraph.locate(GRAPH_FILE);
        try {
            return CampusGraph.load(file);
        } catch (IOException e) {
            System.err.println("Could not read " + file + ": " + e.getMessage());
            return new CampusGraph();
        }
    }

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // fall back to the default look and feel
        }
        SwingUtilities.invokeLater(() -> new CampusNavigator(loadGraph()).setVisible(true));
    }
}
