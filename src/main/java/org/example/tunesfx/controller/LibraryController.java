package org.example.tunesfx.controller;

import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.MouseEvent;
import javafx.stage.DirectoryChooser;
import org.example.tunesfx.utils.Dialogs;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/**
 * Librería de samples: árbol de carpetas locales y externas, menú contextual
 * para refrescar o quitar carpetas y carga de un WAV al hacer doble clic.
 */
public class LibraryController {

    private static final File SAMPLES_DIRECTORY = defaultSamplesDirectory();
    private static final Preferences LIBRARY_PREFERENCES =
            Preferences.userNodeForPackage(LibraryController.class);
    private static final String PREF_LIBRARY_FOLDERS = "libraryFolders";

    private final TreeView<File> libraryTreeView;
    private final Button btnAddToLibrary;
    private final Consumer<File> onSampleChosen;
    private final List<File> externalLibraryFolders = new ArrayList<>();

    public LibraryController(TreeView<File> libraryTreeView,
                             Button btnAddToLibrary,
                             Consumer<File> onSampleChosen) {
        this.libraryTreeView = libraryTreeView;
        this.btnAddToLibrary = btnAddToLibrary;
        this.onSampleChosen = onSampleChosen != null ? onSampleChosen : file -> { };
    }

    /**
     * Carpeta de samples del usuario. Si se pide desde otra clase se puede
     * usar este método estático en lugar de duplicar la ruta.
     */
    public static File getSamplesDirectory() {
        return SAMPLES_DIRECTORY;
    }

    // Samples del usuario
    private static File defaultSamplesDirectory() {
        File base = new File(System.getProperty("user.home"), "Hydra");
        File samples = new File(base, "samples");
        if (!samples.exists()) {
            samples.mkdirs();
        }
        return samples;
    }

    /** Construye el árbol de la librería y enlaza sus eventos. */
    public void initialize() {
        // 1. Ruta Raíz
        File rootDir = SAMPLES_DIRECTORY;

        // 2. Crear el nodo raíz del árbol (invisible si showRoot es false)
        TreeItem<File> rootItem = new TreeItem<>(rootDir);
        rootItem.setExpanded(true);

        // 3. Llenar el árbol recursivamente
        populateTree(rootDir, rootItem);

        // 4. Añadir las carpetas externas que el usuario haya agregado
        loadLibraryFolders();
        for (File folder : externalLibraryFolders) {
            rootItem.getChildren().add(createFolderNode(folder));
        }

        // 5. Asignar al componente visual
        libraryTreeView.setRoot(rootItem);
        libraryTreeView.setShowRoot(false);

        // 6. PERSONALIZAR CÓMO SE VE CADA FILA (CellFactory)
        libraryTreeView.setCellFactory(tv -> new TreeCell<File>() {
            private final ContextMenu contextMenu = new ContextMenu();
            private final MenuItem refreshItem = new MenuItem("Refresh");
            private final SeparatorMenuItem separatorItem = new SeparatorMenuItem();
            private final MenuItem removeItem = new MenuItem("Remove from library");

            {
                refreshItem.setOnAction(event -> refreshLibraryFolder(getTreeItem()));

                removeItem.setStyle("-fx-text-fill: #ff5555;");
                removeItem.setOnAction(event -> removeLibraryFolder(getTreeItem()));

                contextMenu.getItems().addAll(refreshItem, separatorItem, removeItem);
            }

            @Override
            protected void updateItem(File item, boolean empty) {
                super.updateItem(item, empty);

                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    setContextMenu(null);
                } else {
                    setText(item.getName());
                    // Añadir iconos simples si es carpeta o archivo
                    // setGraphic(new ImageView(...));
                    if (item.isDirectory()) {
                        setStyle("-fx-text-fill: #ffffff; -fx-font-weight: bold;"); // Carpetas en blanco negrita

                        // Solo las carpetas externas se pueden quitar de la Library
                        boolean canRemove = isManagedLibraryFolder(item);
                        separatorItem.setVisible(canRemove);
                        removeItem.setVisible(canRemove);
                        setContextMenu(contextMenu);
                    } else {
                        setStyle("-fx-text-fill: #aaaaaa;"); // Archivos en gris
                        setContextMenu(null);
                    }
                }
            }
        });
        // 7. Evento de Doble Clic
        libraryTreeView.setOnMouseClicked(this::handleLibraryClick);
    }

    private TreeItem<File> createFolderNode(File folder) {
        TreeItem<File> item = new TreeItem<>(folder);
        populateTree(folder, item);
        item.setExpanded(true);
        return item;
    }

    private void populateTree(File dir, TreeItem<File> parentItem) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                boolean isWav = file.isFile() && file.getName().toLowerCase().endsWith(".wav");
                boolean isDir = file.isDirectory();

                if (isWav || isDir) {
                    TreeItem<File> item = new TreeItem<>(file);
                    parentItem.getChildren().add(item);

                    if (isDir) {
                        populateTree(file, item);
                    }
                }
            }
        }
    }

    private void handleLibraryClick(MouseEvent event) {
        if (event.getClickCount() == 2) {
            TreeItem<File> selectedItem = libraryTreeView.getSelectionModel().getSelectedItem();

            if (selectedItem != null && selectedItem.getValue().isFile()) {
                File selectedFile = selectedItem.getValue();
                onSampleChosen.accept(selectedFile);
            }
        }
    }

    /** Abre el selector de carpeta y la añade a la librería como carpeta externa. */
    public void addFolderFromChooser() {
        DirectoryChooser directoryChooser = new DirectoryChooser();
        directoryChooser.setTitle("Add sample folder");
        directoryChooser.setInitialDirectory(SAMPLES_DIRECTORY.isDirectory()
                ? SAMPLES_DIRECTORY
                : new File(System.getProperty("user.home")));

        File selectedFolder = directoryChooser.showDialog(btnAddToLibrary.getScene().getWindow());
        if (selectedFolder == null || !selectedFolder.isDirectory()) {
            return;
        }

        File folder = selectedFolder.getAbsoluteFile();
        if (isFolderInLibrary(folder)) {
            showLibraryAlert(Alert.AlertType.INFORMATION, "Folder already in the library",
                    "That folder is already shown in the Library.");
            return;
        }

        externalLibraryFolders.add(folder);
        saveLibraryFolders();

        TreeItem<File> rootItem = libraryTreeView.getRoot();
        if (rootItem == null) {
            return;
        }

        TreeItem<File> folderNode = createFolderNode(folder);
        rootItem.getChildren().add(folderNode);
        libraryTreeView.getSelectionModel().select(folderNode);
    }

    private void refreshLibraryFolder(TreeItem<File> item) {
        if (item == null || item.getValue() == null) {
            return;
        }

        File folder = item.getValue();
        if (!folder.isDirectory()) {
            showLibraryAlert(Alert.AlertType.ERROR, "Folder not available",
                    "The folder \"" + folder.getPath() + "\" no longer exists.");
            return;
        }

        item.getChildren().clear();
        populateTree(folder, item);
        item.setExpanded(true);
    }

    private void removeLibraryFolder(TreeItem<File> item) {
        if (item == null || item.getValue() == null) {
            return;
        }

        File folder = item.getValue().getAbsoluteFile();
        boolean removed = externalLibraryFolders.removeIf(
                existing -> existing.getAbsoluteFile().equals(folder));
        if (!removed) {
            return;
        }

        saveLibraryFolders();

        TreeItem<File> rootItem = item.getParent();
        if (rootItem != null) {
            rootItem.getChildren().remove(item);
        }
    }

    private boolean isFolderInLibrary(File folder) {
        Path samplesPath = SAMPLES_DIRECTORY.toPath().toAbsolutePath().normalize();
        Path folderPath = folder.toPath().toAbsolutePath().normalize();
        if (folderPath.startsWith(samplesPath)) {
            return true;
        }
        return isManagedLibraryFolder(folder);
    }

    private boolean isManagedLibraryFolder(File folder) {
        for (File existing : externalLibraryFolders) {
            if (existing.getAbsoluteFile().equals(folder.getAbsoluteFile())) {
                return true;
            }
        }
        return false;
    }

    private void loadLibraryFolders() {
        externalLibraryFolders.clear();

        String saved;
        try {
            saved = LIBRARY_PREFERENCES.get(PREF_LIBRARY_FOLDERS, "");
        } catch (RuntimeException e) {
            System.err.println("Could not read the library folders: " + e.getMessage());
            return;
        }

        for (String path : saved.split("\n")) {
            if (path.isBlank()) {
                continue;
            }

            File folder = new File(path);
            // Ignora carpetas que se movieron o borraron desde la última ejecución
            if (folder.isDirectory()) {
                externalLibraryFolders.add(folder.getAbsoluteFile());
            }
        }
    }

    private void saveLibraryFolders() {
        StringBuilder builder = new StringBuilder();
        for (File folder : externalLibraryFolders) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(folder.getAbsolutePath());
        }

        try {
            LIBRARY_PREFERENCES.put(PREF_LIBRARY_FOLDERS, builder.toString());
        } catch (RuntimeException e) {
            System.err.println("Could not save the library folders: " + e.getMessage());
        }
    }

    private void showLibraryAlert(Alert.AlertType type, String header, String content) {
        Alert alert = new Alert(type);
        alert.setTitle("Library");
        alert.setHeaderText(header);
        alert.setContentText(content);
        alert.getDialogPane().setGraphic(null);
        Dialogs.applyEnglishButtons(alert.getDialogPane());
        alert.showAndWait();
    }
}
