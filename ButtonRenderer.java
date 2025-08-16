package shahadalmasabi.ksaupcshutdown;

import javax.swing.*;
import javax.swing.table.TableCellRenderer;
import java.awt.*;

/**
 * @author Shahad Almasabi
 */
// This class is responsible for how the "Shutdown" or "Cancel" buttons
// look inside a JTable cell (acts as the renderer for the button column).
public class ButtonRenderer extends JButton implements TableCellRenderer {

    // Constructor: sets up the style of the button
    public ButtonRenderer() {
        setOpaque(true); // Makes sure the button is drawn with its background color
        setFont(new Font("Calibri", Font.BOLD, 14)); // Sets font style and size
        setForeground(Color.WHITE); // Sets text color to white
        setBackground(new Color(0x0c3c18)); // Sets background color (dark green)
        setBorder(BorderFactory.createLineBorder(new Color(0x0a2e13), 2)); // Adds a border (slightly darker green)
        setFocusPainted(false); // Prevents focus highlight when clicking the button
    }

    // This method is called every time a cell in the table needs to be drawn.
    // It customizes the appearance of the button inside the cell.
    @Override
    public Component getTableCellRendererComponent(
            JTable table, Object value, boolean isSelected,
            boolean hasFocus, int row, int column) {

        // Sets the button's text (for example "Shutdown" or "Cancel")
        setText((value == null) ? "" : value.toString());

        // If the cell is selected (user clicks on it), use a slightly lighter green
        if (isSelected) {
            setBackground(new Color(0x115122));
        } else {
            // Otherwise, keep the default dark green background
            setBackground(new Color(0x0c3c18));
        }

        // Return this button as the renderer component for the table cell
        return this;
    }
}


