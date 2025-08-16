package shahadalmasabi.ksaupcshutdown;

/**
 * @author Shahad Almasabi
 */

// This interface is used to define a "callback" for when a button inside a JTable row is clicked.
// Specifically, it is designed for the Shutdown button that appears in each row of your batches.
//
// By using an interface, we separate the "button click event" from the actual code that performs
// the shutdown. This makes the program more flexible and easier to extend later.
public interface RowButtonClickListener {

    // This method will be called whenever the Shutdown button in a row is clicked.
    //
    // Parameters:
    //   row        -> the row number (index) where the button was clicked
    //   batchIndex -> the index of the batch tab (Batch1, Batch2, etc.) where the row belongs
    //
    // Example: if user clicks the Shutdown button in row 2 of Batch3,
    //          onShutdownButtonClick(2, 2) will be called.
    void onShutdownButtonClick(int row, int batchIndex);
}
