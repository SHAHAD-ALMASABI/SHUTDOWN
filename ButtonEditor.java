package shahadalmasabi.ksaupcshutdown;

/**
 * @author Shahad Almasabi
 */
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

// This class is responsible for handling the actual "button click" event
// inside a JTable cell. It works together with ButtonRenderer.
// While ButtonRenderer controls the LOOK of the button, ButtonEditor
// controls what happens when the button is CLICKED.
public class ButtonEditor extends DefaultCellEditor {

    private final JButton button; // The button that will appear inside the cell
    private String label;         // The text displayed on the button (e.g. "Shutdown" or "Cancel")
    private boolean isPushed;     // Tracks if the button was pressed
    private final ButtonClickListener listener; // Listener that will handle the action when button is clicked
    private int row;              // The row index of the button that was clicked

    // Functional interface: allows us to pass a "function" for the button click
    // Example: listener.onClick(row) will call your shutdown/cancel logic for that row
    public interface ButtonClickListener {

        void onClick(int row);
    }

    // Constructor: sets up the button editor with a checkbox (needed for DefaultCellEditor) 
    // and the custom click listener that defines what should happen when the button is clicked
    public ButtonEditor(JCheckBox checkBox, ButtonClickListener listener) {
        super(checkBox); // Call the parent constructor
        this.listener = listener;

        // Create the actual button
        button = new JButton();
        button.setOpaque(true);          // Ensures background color is visible
        button.setFocusable(false);      // Prevents button from stealing focus in the table
        button.setBorderPainted(false);  // Cleaner look (no border inside cell)

        // Add action when button is clicked
        button.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fireEditingStopped(); // MUST be called so the table stops "editing mode"
                if (listener != null) {
                    listener.onClick(row); // Passes the clicked row to your custom logic
                }
            }
        });
    }

    // Called when the cell enters "edit mode" (when user clicks on the button inside the cell)
    @Override
    public Component getTableCellEditorComponent(JTable table, Object value,
            boolean isSelected, int row, int column) {
        this.row = row; // Save which row's button is being clicked
        this.label = (value == null) ? "" : value.toString(); // Get the text for the button
        button.setText(label); // Set the button text (e.g. "Shutdown")
        isPushed = true;       // Mark that the button is pressed
        return button;         // Return the button to be displayed in the table cell
    }

    // Returns the value of the editor (the button label in this case)
    @Override
    public Object getCellEditorValue() {
        isPushed = false; // Reset button state
        return label;     // Return the label (button text)
    }

    // Called when editing should stop (after a button click for example)
    @Override
    public boolean stopCellEditing() {
        isPushed = false; // Reset the "pressed" state
        return super.stopCellEditing(); // Tell the table that editing is done
    }
}
