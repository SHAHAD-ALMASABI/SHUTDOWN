
package shahadalmasabi.ksaupcshutdown;

/**
 * @author Shahad Almasabi
 */
import org.jdesktop.swingx.JXDatePicker;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.io.RandomAccessFile;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;

// Main class that handles the GUI and logic for managing PC shutdowns
public class MultiPCShutdownClient {

    // -------------------------
    // Simple data holder for a device (name + IP)
    // -------------------------
    static class DeviceEntry {

        String name; // Device display name (e.g., "Lab-PC-01")
        String ip;   // Device IP address (e.g., "10.0.0.12")

        DeviceEntry(String name, String ip) {
            this.name = name;
            this.ip = ip;
        }
    }

    // -------------------------
    // Top-level UI and data fields
    // -------------------------
    // Main application window (Swing frame)
    private JFrame frame;

    // Thread pool for network tasks (static so static methods can use it)
    private static final ExecutorService networkPool = Executors.newFixedThreadPool(10);

    // Tabbed pane to switch between the 4 batches and the "Scheduled Shutdowns" tab
    private JTabbedPane tabbedPane;

    // Map from batch name (e.g., "Batch1") to the JTable showing its devices
    private Map<String, JTable> batchTables = new HashMap<>();

    // Table models for each batch (Batch1–Batch4); model is the data behind a JTable
    private DefaultTableModel[] tableModels = new DefaultTableModel[4];

    // Batch names (also used as tab titles)
    private final String[] batches = {"Batch1", "Batch2", "Batch3", "Batch4"};

    // Column headers for each batch's device table
    private final String[] columns = {"Name", "Status", "IP Address", "Shutdown"};

    // File where devices are saved persistently across runs
    private final String DEVICE_FILE = "devices.txt";

    // "Scheduled Shutdowns" table and its model
    private JTable scheduleTable;
    private DefaultTableModel scheduleTableModel;

    // File where scheduled shutdown entries are saved
    private final String SCHEDULE_FILE = "scheduled_shutdowns.txt";

    // A scheduler to run shutdown commands in the future
    private ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);

    // Map of scheduled entry ID -> ScheduledFuture (lets us cancel tasks)
    private Map<Integer, ScheduledFuture<?>> scheduledTasks = new HashMap<>();

    // (Declared but not directly used here; kept if you integrate elsewhere)
    private Map<Integer, ScheduledFuture<?>> scheduledJobs = new ConcurrentHashMap<>();

    // Auto-increment ID used to uniquely identify scheduled entries
    private int nextScheduleId = 1;

    // -------------------------
    // App entry point
    // -------------------------
    public static void main(String[] args) {
        // Ensure only one instance of the app runs per machine/user
        enforceSingleInstance();

        // Build and show the GUI on the Swing event dispatch thread
        SwingUtilities.invokeLater(() -> {
            try {
                System.out.println("Starting app...");
                new MultiPCShutdownClient().createAndShowGUI();
                System.out.println("GUI created successfully.");
            } catch (ParseException ex) {
                // Log a parsing error (from loading scheduled times)
                System.getLogger(MultiPCShutdownClient.class.getName())
                        .log(System.Logger.Level.ERROR, (String) null, ex);
            }
        });
    }

    // -------------------------
    // GUI creation and setup
    // -------------------------
    private void createAndShowGUI() throws ParseException {
        System.out.println("Creating GUI...");

        // Create main window
        frame = new JFrame("KSAU PCs ShutDown Client");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE); // (duplicate line is harmless)

        // When user closes the window, also stop the network thread pool
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                networkPool.shutdown();
            }
        });

        // Window size and layout
        frame.setSize(900, 600);
        frame.setLayout(new BorderLayout());

        // Global font styling for a consistent look-and-feel
        Font customFont = new Font("Calibri", Font.BOLD, 14);
        UIManager.put("Button.font", customFont);
        UIManager.put("Label.font", customFont);
        UIManager.put("Table.font", customFont);
        UIManager.put("TableHeader.font", customFont);
        UIManager.put("TabbedPane.font", customFont);
        UIManager.put("ComboBox.font", customFont);
        UIManager.put("Panel.font", customFont);

        // Tabs container (batches + scheduled shutdowns)
        tabbedPane = new JTabbedPane();
        tabbedPane.setBackground(new Color(0x0c3c18)); // Dark green (tab background)
        tabbedPane.setForeground(Color.WHITE);          // White tab text

        // Create one tab per batch (Batch1–Batch4)
        for (int i = 0; i < batches.length; i++) {
            JPanel panel = createBatchPanel(i); // build the panel with table
            tabbedPane.addTab(batches[i], panel);
        }

        // Create and add the "Scheduled Shutdowns" tab
        JPanel schedulePanel = createSchedulePanel();
        tabbedPane.addTab("Scheduled Shutdowns", schedulePanel);

        // Bottom control panel with main action buttons
        JPanel controlPanel = new JPanel();
        controlPanel.setBackground(new Color(0x8bc074)); // Light green

        // Buttons: Add, Delete, Schedule
        JButton addDeviceButton = createStyledButton("Add Device");
        JButton deleteDeviceButton = createStyledButton("Delete Device");
        JButton scheduleShutdownButton = createStyledButton("Schedule Shutdown");

        // Hook actions for the bottom buttons
        addDeviceButton.addActionListener(e -> showAddDeviceDialog());
        deleteDeviceButton.addActionListener(e -> showDeleteDeviceDialog());
        scheduleShutdownButton.addActionListener(e -> showScheduleShutdownDialog());

        // Place the buttons in the bottom panel
        controlPanel.add(addDeviceButton);
        controlPanel.add(deleteDeviceButton);
        controlPanel.add(scheduleShutdownButton);

        // Add main sections to the frame
        frame.add(tabbedPane, BorderLayout.CENTER);
        frame.add(controlPanel, BorderLayout.SOUTH);

        // Overall background
        frame.getContentPane().setBackground(new Color(0x8bc074));

        // Load previously saved devices and schedules
        loadDevicesFromFile();
        loadScheduledShutdownsFromFile();

        // Begin periodic status updates (Online/Offline)
        startStatusUpdater();

        // Show the window
        frame.setVisible(true);

        System.out.println("Creating GUI now...");
    }

    // Helper to create a styled JButton (for visual consistency)
    private JButton createStyledButton(String text) {
        JButton button = new JButton(text);
        button.setBackground(new Color(0x0c3c18)); // Dark green
        button.setForeground(Color.WHITE);         // White text
        button.setFocusPainted(false);             // Remove focus ring
        button.setFont(new Font("Calibri", Font.BOLD, 14));
        return button;
    }

    // -------------------------
    // Build one "Batch" tab: table of devices + "Shutdown All" button
    // -------------------------
    private JPanel createBatchPanel(final int index) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(new Color(0xc8fbb2)); // Very light green

        // Create the table model for this batch (no rows initially)
        tableModels[index] = new DefaultTableModel(columns, 0);

        // Create the JTable tied to the model
        final JTable table = new JTable(tableModels[index]) {
            // Only allow editing the "Shutdown" column so buttons can be clicked
            public boolean isCellEditable(int row, int column) {
                return column == 3; // 0=Name,1=Status,2=IP,3=Shutdown
            }
        };

        // Table styling
        table.setFont(new Font("Calibri", Font.BOLD, 14));
        table.setRowHeight(25);
        table.getTableHeader().setBackground(new Color(0x8bc074)); // Header background
        table.getTableHeader().setForeground(Color.BLACK);
        table.getTableHeader().setFont(new Font("Calibri", Font.BOLD, 14));

        // ----- "Shutdown" button column -----
        // Renderer draws a button in each row of the column
        table.getColumn("Shutdown").setCellRenderer(new ButtonRenderer());
        final int batchIndex = index;

        // Editor handles the click; the lambda receives the row index
        table.getColumn("Shutdown").setCellEditor(
                new ButtonEditor(new JCheckBox(), (row) -> {
                    // Get the selected device's name & IP from the model
                    String name = (String) tableModels[batchIndex].getValueAt(row, 0);
                    String ip = (String) tableModels[batchIndex].getValueAt(row, 2);

                    // Send the shutdown command immediately for that device
                    sendShutdownCommand(ip, name);
                })
        );

        // Keep a reference to this JTable by batch name
        batchTables.put(batches[index], table);

        // Scroll pane so the table can scroll if long
        JScrollPane scrollPane = new JScrollPane(table);
        panel.add(scrollPane, BorderLayout.CENTER);

        // "Shutdown All" button applies to all rows in this batch
        JButton shutdownAllButton = createStyledButton("Shutdown All");
        shutdownAllButton.addActionListener(e -> shutdownAllDevicesInBatch(index));
        panel.add(shutdownAllButton, BorderLayout.SOUTH);

        return panel;
    }

    // -------------------------
    // Build the "Scheduled Shutdowns" tab
    // -------------------------
    private JPanel createSchedulePanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(new Color(0x8bc074)); // Light green

        // Table model includes hidden ID column in the MODEL (index 0),
        // but we will remove it from the VIEW (so the user doesn't see it).
        scheduleTableModel = new DefaultTableModel(
                new Object[]{"ID", "Device", "IP", "Scheduled Time", "Cancel"}, 0
        ) {
            @Override
            public boolean isCellEditable(int row, int column) {
                // Only allow clicking in the Cancel column
                return column == 4;
            }
        };

        // Build the table with the model
        scheduleTable = new JTable(scheduleTableModel);

        // Style the schedule table
        scheduleTable.setFont(new Font("Calibri", Font.BOLD, 14));
        scheduleTable.setRowHeight(25);
        scheduleTable.getTableHeader().setBackground(new Color(0x8bc074));
        scheduleTable.getTableHeader().setForeground(Color.BLACK);
        scheduleTable.getTableHeader().setFont(new Font("Calibri", Font.BOLD, 14));

        // Renderer + editor for the Cancel button
        TableColumn cancelCol = scheduleTable.getColumn("Cancel");
        cancelCol.setCellRenderer(new ButtonRenderer());
        cancelCol.setCellEditor(new ButtonEditor(new JCheckBox(), viewRow -> {
            // The editor gives us the VIEW row; convert to MODEL row
            int modelRow = scheduleTable.convertRowIndexToModel(viewRow);
            handleCancelScheduledButton(modelRow); // perform cancel action
        }));

        // Hide the "ID" column from the VIEW (still exists in the MODEL)
        TableColumnModel tcm = scheduleTable.getColumnModel();
        TableColumn idColumn = tcm.getColumn(0);        // model index 0 is ID
        scheduleTable.removeColumn(idColumn);           // hides the column visually

        // Add the table to the panel
        JScrollPane scrollPane = new JScrollPane(scheduleTable);
        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    // -------------------------
    // Send a local cancel command (Windows "shutdown /a") for a device
    // -------------------------
    private void sendCancelCommand(String ipAddress, String deviceName) {
        String sysRoot = System.getenv("SystemRoot");
        // Prefer the real Windows shutdown.exe path to avoid PATH issues
        String shutdownExe = (sysRoot != null)
                ? sysRoot + File.separator + "System32" + File.separator + "shutdown.exe"
                : "shutdown";

        try {
            // /a aborts a pending shutdown on the current machine
            new ProcessBuilder(shutdownExe, "/a")
                    .redirectErrorStream(true)
                    .start();

            JOptionPane.showMessageDialog(
                    frame,
                    "Cancelled shutdown for: " + deviceName
            );
        } catch (IOException ex) {
            // If it fails, show an error dialog
            showError("Failed to cancel shutdown for " + deviceName + ": " + ex.getMessage());
        }
    }

    /*
    // Older version kept for reference
    private void sendCancelCommand(String ipAddress, String deviceName) {
        try {
            new ProcessBuilder("shutdown", "/a").start();
            JOptionPane.showMessageDialog(null,
                    "Cancelled shutdown for: " + deviceName);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(null,
                    "Failed to cancel shutdown for " + deviceName + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
     */
    // -------------------------
    // "Cancel" button handler in the Schedule table
    // -------------------------
    private void handleCancelScheduledButton(int modelRow) {
        // Safety check (row index must be valid)
        if (modelRow < 0 || modelRow >= scheduleTableModel.getRowCount()) {
            return;
        }

        // Read the fields from the MODEL row:
        // Model columns: 0=ID, 1=Device, 2=IP, 3=Time, 4=Cancel
        int id = getScheduledIdForRow(modelRow);
        String deviceName = String.valueOf(scheduleTableModel.getValueAt(modelRow, 1));
        String ipAddress = String.valueOf(scheduleTableModel.getValueAt(modelRow, 2));

        // Cancel any pending scheduled task in memory
        ScheduledFuture<?> future = scheduledTasks.remove(id);
        if (future != null) {
            future.cancel(false);
        }

        // Abort shutdown locally (if one was queued on the local machine)
        sendCancelCommand(ipAddress, deviceName);

        // Remove the row from the UI table
        scheduleTableModel.removeRow(modelRow);

        // Remove it from the persistent schedule file too
        removeScheduledShutdownFromFile(id);
    }

    // -------------------------
    // Add-Device dialog (Name, IP, Batch)
    // -------------------------
    private void showAddDeviceDialog() {
        // Text inputs for name and IP
        JTextField nameField = new JTextField();
        nameField.setFont(new Font("Calibri", Font.BOLD, 14));

        JTextField ipField = new JTextField();
        ipField.setFont(new Font("Calibri", Font.BOLD, 14));

        // Choose which batch (tab) to add to
        JComboBox<String> batchBox = new JComboBox<>(batches);
        batchBox.setFont(new Font("Calibri", Font.BOLD, 14));

        // Build the modal dialog content
        JDialog dialog = new JDialog(frame, "Add Device", true);
        dialog.setLayout(new GridLayout(0, 1, 5, 5));
        dialog.getContentPane().setBackground(new Color(0x8bc074));

        // Add label/inputs
        dialog.add(createStyledLabel("Device Name:"));
        dialog.add(nameField);
        dialog.add(createStyledLabel("IP Address:"));
        dialog.add(ipField);
        dialog.add(createStyledLabel("Select Batch:"));
        dialog.add(batchBox);

        // Button row (Add / Cancel)
        JPanel buttonsPanel = new JPanel();
        buttonsPanel.setBackground(new Color(0x8bc074));

        JButton addButton = createStyledButton("Add");
        JButton cancelButton = createStyledButton("Cancel");

        buttonsPanel.add(addButton);
        buttonsPanel.add(cancelButton);
        dialog.add(buttonsPanel);

        // Add button: validate input, add to UI+file, close dialog
        addButton.addActionListener(e -> {
            String name = nameField.getText().trim();
            String ip = ipField.getText().trim();
            String batch = (String) batchBox.getSelectedItem();

            // Simple validation: both fields must be filled
            if (!name.isEmpty() && !ip.isEmpty()) {
                addDeviceToTable(name, ip, batch);   // add to UI
                saveDeviceToFile(name, ip, batch);   // persist in file
                dialog.dispose();                    // close dialog
            } else {
                JOptionPane.showMessageDialog(dialog, "Name and IP cannot be empty.");
            }
        });

        // Cancel button: just close the dialog
        cancelButton.addActionListener(e -> dialog.dispose());

        // Size and display modal dialog
        dialog.setSize(500, 300);
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    // -------------------------
    // Delete-Device dialog (pick an existing device to remove)
    // -------------------------
    private void showDeleteDeviceDialog() {
        // Gather all devices from all batches
        List<DeviceEntry> allDevices = getAllDevices();
        if (allDevices.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No devices available to delete.");
            return;
        }

        // Display names like "PC-01 (10.0.0.5)"
        String[] deviceNames = new String[allDevices.size()];
        for (int i = 0; i < allDevices.size(); i++) {
            DeviceEntry d = allDevices.get(i);
            deviceNames[i] = d.name + " (" + d.ip + ")";
        }

        // Build the modal dialog
        JComboBox<String> deviceBox = new JComboBox<>(deviceNames);
        deviceBox.setFont(new Font("Calibri", Font.BOLD, 14));

        JDialog dialog = new JDialog(frame, "Delete Device", true);
        dialog.setLayout(new GridLayout(0, 1, 5, 5));
        dialog.getContentPane().setBackground(new Color(0x8bc074));

        dialog.add(createStyledLabel("Select Device to Delete:"));
        dialog.add(deviceBox);

        JPanel buttonsPanel = new JPanel();
        buttonsPanel.setBackground(new Color(0x8bc074));

        JButton deleteButton = createStyledButton("Delete");
        JButton cancelButton = createStyledButton("Cancel");

        buttonsPanel.add(deleteButton);
        buttonsPanel.add(cancelButton);
        dialog.add(buttonsPanel);

        // Delete action: remove from file and reload the tables
        deleteButton.addActionListener(e -> {
            int selectedIndex = deviceBox.getSelectedIndex();
            if (selectedIndex < 0) {
                JOptionPane.showMessageDialog(dialog, "Please select a device.");
                return;
            }

            DeviceEntry selectedDevice = allDevices.get(selectedIndex);
            // Find which batch it belongs to by scanning the models
            String batch = findBatchForDevice(selectedDevice);

            // Remove from file and refresh the UI tables
            removeDeviceFromFile(selectedDevice.name, selectedDevice.ip, batch);
            reloadTables();
            dialog.dispose();
        });

        // Cancel action: close dialog
        cancelButton.addActionListener(e -> dialog.dispose());

        // Size and show dialog
        dialog.setSize(300, 150);
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    // -------------------------
    // Find the batch name (e.g. "Batch1") where a given device currently resides
    // -------------------------
    private String findBatchForDevice(DeviceEntry device) {
        for (int i = 0; i < batches.length; i++) {
            DefaultTableModel model = tableModels[i];
            if (model == null) {
                continue;
            }
            for (int row = 0; row < model.getRowCount(); row++) {
                String name = (String) model.getValueAt(row, 0);
                String ip = (String) model.getValueAt(row, 2);
                if (name.equals(device.name) && ip.equals(device.ip)) {
                    return batches[i];
                }
            }
        }
        // If not found (shouldn't happen if UI and file are in sync)
        return "";
    }

    // Create a styled JLabel (used in dialogs)
    private JLabel createStyledLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(new Font("Calibri", Font.BOLD, 14));
        label.setForeground(Color.BLACK);
        return label;
    }

    // -------------------------
    // Schedule-Shutdown dialog (choose device, date, and time)
    // -------------------------
    private void showScheduleShutdownDialog() {
        final JDialog dialog = new JDialog(frame, "Schedule Shutdown", true);
        dialog.setLayout(new GridLayout(4, 2, 5, 5));
        dialog.getContentPane().setBackground(new Color(0x8bc074));

        // Build list of all devices from all batches
        final List<DeviceEntry> allDevices = getAllDevices();
        if (allDevices.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No devices available to schedule shutdown.");
            return;
        }

        String[] deviceNames = new String[allDevices.size()];
        for (int i = 0; i < allDevices.size(); i++) {
            deviceNames[i] = allDevices.get(i).name + " (" + allDevices.get(i).ip + ")";
        }

        // Choose device to schedule
        final JComboBox<String> deviceBox = new JComboBox<>(deviceNames);
        deviceBox.setFont(new Font("Calibri", Font.BOLD, 14));

        // Date picker (requires SwingX JXDatePicker in your project)
        final JXDatePicker datePicker = new JXDatePicker();
        datePicker.setFont(new Font("Calibri", Font.BOLD, 14));

        // Time picker (HH:mm) using JSpinner
        SpinnerDateModel timeModel = new SpinnerDateModel();
        final JSpinner timeSpinner = new JSpinner(timeModel);
        JSpinner.DateEditor timeEditor = new JSpinner.DateEditor(timeSpinner, "HH:mm");
        timeSpinner.setEditor(timeEditor);
        timeSpinner.setFont(new Font("Calibri", Font.BOLD, 14));

        // Action buttons
        JButton scheduleButton = createStyledButton("Schedule");
        JButton cancelButton = createStyledButton("Cancel");

        // When the user clicks "Schedule"
        scheduleButton.addActionListener(e -> {
            int deviceIndex = deviceBox.getSelectedIndex();
            Date selectedDate = datePicker.getDate();
            Date selectedTime = (Date) timeSpinner.getValue();

            // Validate selections
            if (deviceIndex < 0) {
                JOptionPane.showMessageDialog(dialog, "Please select a device.");
                return;
            }
            if (selectedDate == null) {
                JOptionPane.showMessageDialog(dialog, "Please select a date.");
                return;
            }

            // Combine date + time into a single Date object
            Calendar calendar = Calendar.getInstance();
            calendar.setTime(selectedDate);

            Calendar timeCal = Calendar.getInstance();
            timeCal.setTime(selectedTime);

            calendar.set(Calendar.HOUR_OF_DAY, timeCal.get(Calendar.HOUR_OF_DAY));
            calendar.set(Calendar.MINUTE, timeCal.get(Calendar.MINUTE));
            calendar.set(Calendar.SECOND, 0);
            calendar.set(Calendar.MILLISECOND, 0);

            Date finalDateTime = calendar.getTime();

            // Must be a future time
            if (finalDateTime.before(new Date())) {
                JOptionPane.showMessageDialog(dialog, "Scheduled time must be in the future.");
                return;
            }

            // Schedule the task for the selected device
            DeviceEntry selectedDevice = allDevices.get(deviceIndex);
            scheduleShutdown(selectedDevice.name, selectedDevice.ip, finalDateTime);
            dialog.dispose();
        });

        // Cancel: close dialog
        cancelButton.addActionListener(e -> dialog.dispose());

        // Lay out the dialog controls
        dialog.add(createStyledLabel("Select Device:"));
        dialog.add(deviceBox);
        dialog.add(createStyledLabel("Select Date:"));
        dialog.add(datePicker);
        dialog.add(createStyledLabel("Select Time:"));
        dialog.add(timeSpinner);
        dialog.add(scheduleButton);
        dialog.add(cancelButton);

        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    // -------------------------
    // Gather all devices from all batches (used by scheduling & deletion)
    // -------------------------
    private List<DeviceEntry> getAllDevices() {
        List<DeviceEntry> devices = new ArrayList<>();
        for (int i = 0; i < tableModels.length; i++) {
            DefaultTableModel model = tableModels[i];
            if (model == null) {
                continue;
            }
            for (int row = 0; row < model.getRowCount(); row++) {
                String name = (String) model.getValueAt(row, 0);
                String ip = (String) model.getValueAt(row, 2);
                devices.add(new DeviceEntry(name, ip));
            }
        }
        return devices;
    }

    // -------------------------
    // Create and store a scheduled shutdown entry
    // -------------------------
    private void scheduleShutdown(String name, String ip, Date time) {
        final int id = nextScheduleId++;                     // Allocate new unique ID
        long delay = time.getTime() - System.currentTimeMillis(); // How long until execution

        // Submit a task to run at the scheduled time
        ScheduledFuture<?> future = scheduler.schedule(() -> {
            // When time arrives: send shutdown command
            sendShutdownCommand(ip, name);

            // Then remove the row from UI / file (on the Swing thread)
            SwingUtilities.invokeLater(() -> removeScheduledShutdownById(id));
        }, delay, TimeUnit.MILLISECONDS);

        // Keep a reference so we can cancel if needed
        scheduledTasks.put(id, future);

        // Add the entry to UI and to the persistent file
        addScheduledShutdownToTable(id, name, ip, time);
        saveScheduledShutdownToFile(id, name, ip, time);
    }

    // Remove one scheduled entry (by ID) from UI+file (used after it runs)
    private void removeScheduledShutdownById(int id) {
        for (int row = 0; row < scheduleTableModel.getRowCount(); row++) {
            if (getScheduledIdForRow(row) == id) {
                // Also cancel the future if still there
                ScheduledFuture<?> future = scheduledTasks.remove(id);
                if (future != null) {
                    future.cancel(false);
                }
                // Remove from UI
                scheduleTableModel.removeRow(row);
                // And from file
                removeScheduledShutdownFromFile(id);
                break;
            }
        }
    }

    // Add a row to the Schedule table (formatting time as "yyyy-MM-dd HH:mm")
    private void addScheduledShutdownToTable(int id, String name, String ip, Date time) {
        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        scheduleTableModel.addRow(new Object[]{id, name, ip, df.format(time), "Cancel"});
    }

    // Obtain the scheduled entry's ID from a given table MODEL row
    private int getScheduledIdForRow(int row) {
        if (row < 0 || row >= scheduleTableModel.getRowCount()) {
            return -1;
        }
        Object idObj = scheduleTableModel.getValueAt(row, 0); // model column 0 = ID
        if (idObj instanceof Integer) {
            return (Integer) idObj;
        }
        try {
            return Integer.parseInt(String.valueOf(idObj));
        } catch (Exception ex) {
            return -1;
        }
    }

    // Save one scheduled entry to disk (append mode)
    private void saveScheduledShutdownToFile(int id, String name, String ip, Date time) {
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(SCHEDULE_FILE, true))) {
            SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            writer.write(id + "," + name + "," + ip + "," + df.format(time));
            writer.newLine();
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    // Remove one scheduled entry from disk by matching its ID prefix
    private void removeScheduledShutdownFromFile(int id) {
        File inputFile = new File(SCHEDULE_FILE);
        File tempFile = new File("scheduled_temp.txt");

        try (BufferedReader reader = new BufferedReader(new FileReader(inputFile)); BufferedWriter writer = new BufferedWriter(new FileWriter(tempFile))) {

            String line;
            while ((line = reader.readLine()) != null) {
                // Keep any line that doesn't start with the target "id,"
                if (!line.startsWith(id + ",")) {
                    writer.write(line);
                    writer.newLine();
                }
            }
        } catch (IOException ex) {
            ex.printStackTrace();
        }

        // Replace the original file with the trimmed temp file
        if (inputFile.delete()) {
            tempFile.renameTo(inputFile);
        }
    }

    // -------------------------
    // Load scheduled entries on startup (skip expired ones)
    // -------------------------
    private void loadScheduledShutdownsFromFile() throws ParseException {
        File file = new File(SCHEDULE_FILE);
        if (!file.exists()) {
            return; // Nothing to load
        }

        SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        Date now = new Date();

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;

            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(",", 4);
                if (parts.length < 4) {
                    continue; // Skip malformed lines
                }

                int id = Integer.parseInt(parts[0]);
                String name = parts[1];
                String ip = parts[2];
                Date scheduledTime = df.parse(parts[3]);

                // Skip entries older than 14 days (auto-clean)
                if (now.getTime() - scheduledTime.getTime() > 14L * 24 * 3600 * 1000) {
                    continue;
                }

                long delay = scheduledTime.getTime() - now.getTime();

                if (delay > 0) {
                    // Future time: re-schedule it so it still triggers
                    final int scheduleId = id;
                    ScheduledFuture<?> future = scheduler.schedule(() -> {
                        sendShutdownCommand(ip, name);
                        SwingUtilities.invokeLater(() -> removeScheduledShutdownById(scheduleId));
                    }, delay, TimeUnit.MILLISECONDS);

                    scheduledTasks.put(scheduleId, future);
                    addScheduledShutdownToTable(scheduleId, name, ip, scheduledTime);
                }

                // Make sure our "nextScheduleId" stays ahead of the largest loaded ID
                if (id >= nextScheduleId) {
                    nextScheduleId = id + 1;
                }
            }
        } catch (IOException | ParseException ex) {
            ex.printStackTrace();
        }
    }

    // -------------------------
    // Add a device row to the correct batch table (UI only)
    // -------------------------
    private void addDeviceToTable(String name, String ip, String batch) {
        int index = Arrays.asList(batches).indexOf(batch);
        if (index >= 0) {
            // New rows start with "Unknown" status until the next ping cycle
            tableModels[index].addRow(new Object[]{name, "Unknown", ip, "Shutdown"});
        }
    }

    // -------------------------
    // Send "Shutdown" to every device in a batch (by iterating rows)
    // -------------------------
    private void shutdownAllDevicesInBatch(int batchIndex) {
        DefaultTableModel model = tableModels[batchIndex];
        for (int i = 0; i < model.getRowCount(); i++) {
            String ip = (String) model.getValueAt(i, 2);
            // We send "all" as name here but you could send each device name too
            sendShutdownCommand(ip, "all");
        }
    }

    // -------------------------
    // Send a shutdown request to a remote IP (non-blocking)
    // -------------------------
    public static void sendShutdownCommand(String ipAddress, String deviceName) {
        // Run in thread pool so the UI stays responsive
        networkPool.submit(() -> {
            int port = 55999; // Your server listens on this port

            try (Socket socket = new Socket()) {
                // Try to connect with 1.5 second timeout
                socket.connect(new InetSocketAddress(ipAddress, port), 1500);
                socket.setSoTimeout(1500);

                // Send a simple text command "SHUTDOWN"
                PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
                out.println("SHUTDOWN");

                System.out.println("Shutdown command sent to: " + deviceName);
            } catch (UnknownHostException e) {
                // If IP is invalid or DNS failed
                showError("Invalid IP: " + deviceName);
            } catch (SocketTimeoutException e) {
                // Couldn't reach the host in time
                showError("Timed out trying to reach " + deviceName);
            } catch (IOException e) {
                // Any other network/IO errors
                showError("Error reaching " + deviceName + e.getMessage());
            }
        });
    }

    // Show an error message in both console and a dialog
    private static void showError(String message) {
        System.err.println(message);
        JOptionPane.showMessageDialog(null, message, "Shutdown Error", JOptionPane.ERROR_MESSAGE);
    }

    // -------------------------
    // Periodic status updater (every 10 seconds)
    // -------------------------
    private void startStatusUpdater() {
        // Swing Timer triggers action on the UI thread
        javax.swing.Timer timer = new javax.swing.Timer(10000, e -> { // every 10 seconds
            for (int i = 0; i < tableModels.length; i++) {
                DefaultTableModel model = tableModels[i];
                if (model == null) {
                    continue;
                }

                for (int j = 0; j < model.getRowCount(); j++) {
                    final int row = j;
                    final DefaultTableModel targetModel = model;
                    final String ip = (String) model.getValueAt(j, 2);

                    // Check status in background (network thread pool)
                    networkPool.submit(() -> {
                        String status = getDeviceStatus(ip);
                        // Update the table cell on the Swing thread
                        SwingUtilities.invokeLater(() -> {
                            targetModel.setValueAt(status, row, 1);
                        });
                    });
                }
            }
        });
        timer.start(); // Begin the periodic updates
    }

    // Ask the remote server for status; returns "Online", "Offline", or "Unknown"
    private String getDeviceStatus(String ip) {
        try (Socket socket = new Socket(ip, 55999); PrintWriter out = new PrintWriter(socket.getOutputStream(), true); BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {

            out.println("STATUS");           // Request status from server
            String response = in.readLine(); // Expect a one-line reply

            if ("ONLINE".equalsIgnoreCase(response)) {
                return "Online";            // Server says device is up
            } else {
                return "Unknown";           // Unexpected response format
            }
        } catch (IOException e) {
            return "Offline";               // Can't connect => treat as offline
        }
    }

    // -------------------------
    // Device persistence (save one device to file)
    // -------------------------
    private void saveDeviceToFile(String name, String ip, String batch) {
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(DEVICE_FILE, true))) {
            writer.write(name + "," + ip + "," + batch);
            writer.newLine();
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    // Remove one device entry from file; rewrite file without that line
    private void removeDeviceFromFile(String name, String ip, String batch) {
        File inputFile = new File(DEVICE_FILE);
        File tempFile = new File("temp_devices.txt");

        try (BufferedReader reader = new BufferedReader(new FileReader(inputFile)); BufferedWriter writer = new BufferedWriter(new FileWriter(tempFile))) {

            String line;
            while ((line = reader.readLine()) != null) {
                // Only keep lines that are NOT the one we want to remove
                if (!line.equals(name + "," + ip + "," + batch)) {
                    writer.write(line);
                    writer.newLine();
                }
            }
        } catch (IOException ex) {
            ex.printStackTrace();
        }

        // Replace original file with the filtered temp file
        if (inputFile.delete()) {
            tempFile.renameTo(inputFile);
        }
    }

    // Load all device entries from file at startup and populate the UI
    private void loadDevicesFromFile() {
        File file = new File(DEVICE_FILE);
        if (!file.exists()) {
            return; // Nothing to load yet
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;

            while ((line = reader.readLine()) != null) {
                // Expect "name,ip,batch" per line
                String[] parts = line.split(",", 3);
                if (parts.length < 3) {
                    continue; // Skip malformed lines
                }
                String name = parts[0];
                String ip = parts[1];
                String batch = parts[2];

                // Add to the appropriate batch table in the UI
                addDeviceToTable(name, ip, batch);
            }
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    // Clear all batch tables and reload from file (used after deletions)
    private void reloadTables() {
        for (DefaultTableModel model : tableModels) {
            if (model != null) {
                model.setRowCount(0); // Clear all rows
            }
        }
        loadDevicesFromFile(); // Re-populate from disk
    }

    // -------------------------
    // Single-instance enforcement using a file lock
    // -------------------------
    private static FileLock appLock;

    private static void enforceSingleInstance() {
        try {
            // Lock directory in user's home (hidden folder)
            File lockDir = new File(System.getProperty("user.home"), ".ksaupcshutdown");
            if (!lockDir.exists()) {
                lockDir.mkdirs();
            }

            // Lock file path
            File lockFile = new File(lockDir, "app.lock");

            // Try to obtain an exclusive lock
            RandomAccessFile raf = new RandomAccessFile(lockFile, "rw");
            FileChannel channel = raf.getChannel();

            appLock = channel.tryLock();
            if (appLock == null) {
                // Already running: inform and exit
                JOptionPane.showMessageDialog(
                        null,
                        "KSAU PCs ShutDown Client is already running.",
                        "Already running",
                        JOptionPane.INFORMATION_MESSAGE
                );
                System.exit(0);
            }

            // Release the lock on JVM shutdown
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    if (appLock != null) {
                        appLock.release();
                    }
                    channel.close();
                    raf.close();
                } catch (IOException ignored) {
                }
            }));
        } catch (IOException e) {
            // If we can't lock, continue running but log the issue
            System.err.println("Single-instance check failed: " + e.getMessage());
        }
    }
}
