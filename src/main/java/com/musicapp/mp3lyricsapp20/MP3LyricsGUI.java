package com.musicapp.mp3lyricsapp20;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MP3LyricsGUI extends Application {

    private DatabaseManager db;
    private GeniusApiClient geniusApi;
    private LyricsService lyricsService;
    private Stage stage;

    private final ExecutorService worker = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "mp3lyrics-worker");
        t.setDaemon(true);
        return t;
    });

    // Library
    private final ObservableList<SongRecord> songs = FXCollections.observableArrayList();
    private TableView<SongRecord> table;
    private TextField libraryFilter;
    private Label librarySubtitle;
    private Label detailTitle;
    private Label detailSub;
    private TextArea detailLyrics;
    private Button findLyricsBtn;
    private Button saveLyricsBtn;
    private SongRecord shownSong;

    // Search
    private TextField searchArtist;
    private TextField searchTrack;
    private Button searchBtn;
    private ProgressBar searchProgress;
    private Label resultTitle;
    private TextArea searchResult;
    private Button copyBtn;

    // History
    private ListView<DatabaseManager.HistoryRow> historyList;
    private TextArea historyLyrics;
    private Label historyTitle;

    private Label status;

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        db = new DatabaseManager();
        geniusApi = GeniusApiClient.fromEnv();
        lyricsService = new LyricsService();

        Node library = createLibraryView();
        Node search = createSearchView();
        Node history = createHistoryView();
        StackPane content = new StackPane(library, search, history);
        showOnly(content, library);

        ToggleGroup nav = new ToggleGroup();
        ToggleButton navLibrary = navButton("♫  Library", nav, () -> showOnly(content, library));
        ToggleButton navSearch = navButton("⌕  Lyrics search", nav, () -> showOnly(content, search));
        ToggleButton navHistory = navButton("◷  History", nav, () -> {
            showOnly(content, history);
            loadHistory();
        });
        navLibrary.setSelected(true);

        Label brand = new Label("Lyrics");
        brand.getStyleClass().add("brand");
        Label dot = new Label("●");
        dot.getStyleClass().add("brand-dot");
        HBox brandBox = new HBox(8, dot, brand);
        brandBox.setAlignment(Pos.CENTER_LEFT);
        brandBox.setPadding(new Insets(4, 8, 18, 8));

        VBox sidebar = new VBox(6, brandBox, navLibrary, navSearch, navHistory);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPadding(new Insets(24, 14, 14, 14));
        sidebar.setPrefWidth(210);
        sidebar.setMinWidth(210);

        status = new Label("Ready");
        status.getStyleClass().add("status-text");
        HBox statusBar = new HBox(status);
        statusBar.getStyleClass().add("statusbar");

        BorderPane root = new BorderPane();
        root.setLeft(sidebar);
        root.setCenter(content);
        root.setBottom(statusBar);

        Scene scene = new Scene(root, 1240, 780);
        scene.getStylesheets().add(getClass().getResource("styles.css").toExternalForm());

        stage.setTitle("MP3 Lyrics Manager");
        stage.setMinWidth(980);
        stage.setMinHeight(620);
        stage.setScene(scene);
        stage.show();

        loadSongs();
        loadHistory();
    }

    // ------------------------------------------------------------------ views

    private Node createLibraryView() {
        Label title = pageTitle("Library");
        librarySubtitle = new Label("");
        librarySubtitle.getStyleClass().add("page-subtitle");

        libraryFilter = new TextField();
        libraryFilter.setPromptText("Filter by title, artist, album…");
        libraryFilter.setPrefWidth(300);

        Button add = new Button("＋  Add MP3");
        add.getStyleClass().add("primary");
        add.setOnAction(e -> addMp3());

        Button del = new Button("Delete");
        del.getStyleClass().add("danger");
        del.setOnAction(e -> deleteSelected());

        Button refresh = new Button("Refresh");
        refresh.setOnAction(e -> loadSongs());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(10, libraryFilter, spacer, refresh, del, add);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        FilteredList<SongRecord> filtered = new FilteredList<>(songs, s -> true);
        libraryFilter.textProperty().addListener((o, a, q) -> {
            String needle = q == null ? "" : q.trim().toLowerCase();
            filtered.setPredicate(s -> needle.isEmpty()
                    || contains(s.getTitle(), needle)
                    || contains(s.getArtist(), needle)
                    || contains(s.getAlbum(), needle)
                    || contains(s.getGenre(), needle));
            updateLibrarySubtitle(filtered.size());
        });

        table = new TableView<>();
        table.setEditable(true);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        SortedList<SongRecord> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        Label placeholder = new Label("No songs yet\nDrop MP3 files here or press “Add MP3”");
        placeholder.setStyle("-fx-text-alignment: center;");
        table.setPlaceholder(placeholder);

        table.getColumns().add(column("Title", "title", 3.0, (s, v) -> s.setTitle(v)));
        table.getColumns().add(column("Artist", "artist", 2.4, (s, v) -> s.setArtist(v)));
        table.getColumns().add(column("Album", "album", 2.4, (s, v) -> s.setAlbum(v)));
        table.getColumns().add(column("Year", "year", 1.1, (s, v) -> s.setYear(v)));
        table.getColumns().add(column("Genre", "genre", 1.4, (s, v) -> s.setGenre(v)));

        table.getSelectionModel().selectedItemProperty().addListener((o, a, s) -> showSong(s));
        table.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.DELETE) deleteSelected();
        });

        // Right-hand details panel
        detailTitle = new Label("Select a song");
        detailTitle.getStyleClass().add("section-title");
        detailTitle.setWrapText(true);
        detailSub = new Label("Pick a track to see and edit its lyrics");
        detailSub.getStyleClass().add("muted");
        detailSub.setWrapText(true);

        detailLyrics = new TextArea();
        detailLyrics.setWrapText(true);
        detailLyrics.setPromptText("No lyrics yet");
        detailLyrics.getStyleClass().add("lyrics-area");
        detailLyrics.setDisable(true);
        VBox.setVgrow(detailLyrics, Priority.ALWAYS);

        findLyricsBtn = new Button("Find lyrics");
        findLyricsBtn.getStyleClass().add("primary");
        findLyricsBtn.setDisable(true);
        findLyricsBtn.setOnAction(e -> findLyricsForSelected());

        saveLyricsBtn = new Button("Save");
        saveLyricsBtn.setDisable(true);
        saveLyricsBtn.setOnAction(e -> saveLyricsForSelected());

        HBox detailButtons = new HBox(10, findLyricsBtn, saveLyricsBtn);

        VBox detail = new VBox(10, detailTitle, detailSub, detailLyrics, detailButtons);
        detail.getStyleClass().add("card");
        detail.setMinWidth(300);

        SplitPane split = new SplitPane(table, detail);
        split.setDividerPositions(0.66);
        SplitPane.setResizableWithParent(detail, true);
        VBox.setVgrow(split, Priority.ALWAYS);

        VBox header = new VBox(2, title, librarySubtitle);
        VBox root = new VBox(16, header, toolbar, split);
        root.setPadding(new Insets(28, 28, 20, 28));

        // Drag & drop MP3 files straight into the window
        root.setOnDragOver(e -> {
            if (hasMp3(e)) {
                e.acceptTransferModes(TransferMode.COPY);
                if (!table.getStyleClass().contains("drop-hint")) table.getStyleClass().add("drop-hint");
            }
            e.consume();
        });
        root.setOnDragExited(e -> table.getStyleClass().remove("drop-hint"));
        root.setOnDragDropped(e -> {
            table.getStyleClass().remove("drop-hint");
            boolean ok = hasMp3(e);
            if (ok) addFiles(e.getDragboard().getFiles());
            e.setDropCompleted(ok);
            e.consume();
        });

        return root;
    }

    private Node createSearchView() {
        VBox header = new VBox(2, pageTitle("Lyrics search"), subtitle("Find lyrics on Genius by artist and track"));

        searchArtist = new TextField();
        searchArtist.setPromptText("Artist");
        searchTrack = new TextField();
        searchTrack.setPromptText("Track");
        HBox.setHgrow(searchArtist, Priority.ALWAYS);
        HBox.setHgrow(searchTrack, Priority.ALWAYS);

        searchBtn = new Button("Search");
        searchBtn.getStyleClass().add("primary");
        searchBtn.setDefaultButton(true);
        searchBtn.setOnAction(e -> searchLyrics(searchArtist.getText(), searchTrack.getText()));
        searchArtist.setOnAction(e -> searchTrack.requestFocus());
        searchTrack.setOnAction(e -> searchBtn.fire());

        HBox form = new HBox(10, searchArtist, searchTrack, searchBtn);
        form.setAlignment(Pos.CENTER_LEFT);

        searchProgress = new ProgressBar(0);
        searchProgress.setMaxWidth(Double.MAX_VALUE);
        searchProgress.setVisible(false);
        searchProgress.managedProperty().bind(searchProgress.visibleProperty());

        VBox formCard = new VBox(12, form, searchProgress);
        formCard.getStyleClass().add("card");

        resultTitle = new Label("Result");
        resultTitle.getStyleClass().add("section-title");
        copyBtn = new Button("Copy");
        copyBtn.setDisable(true);
        copyBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(searchResult.getText());
            Clipboard.getSystemClipboard().setContent(cc);
            setStatus("Lyrics copied to clipboard");
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox resultHead = new HBox(10, resultTitle, spacer, copyBtn);
        resultHead.setAlignment(Pos.CENTER_LEFT);

        searchResult = new TextArea();
        searchResult.setEditable(false);
        searchResult.setWrapText(true);
        searchResult.setPromptText("Lyrics will appear here");
        searchResult.getStyleClass().add("lyrics-area");
        VBox.setVgrow(searchResult, Priority.ALWAYS);

        VBox resultCard = new VBox(10, resultHead, searchResult);
        resultCard.getStyleClass().add("card");
        VBox.setVgrow(resultCard, Priority.ALWAYS);

        VBox root = new VBox(16, header, formCard, resultCard);
        root.setPadding(new Insets(28, 28, 20, 28));
        return root;
    }

    private Node createHistoryView() {
        VBox header = new VBox(2, pageTitle("History"), subtitle("Your recent searches — cached, so repeats are instant"));

        historyList = new ListView<>();
        historyList.setPlaceholder(new Label("No searches yet"));
        historyList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(DatabaseManager.HistoryRow r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) {
                    setGraphic(null);
                    return;
                }
                Label t = new Label(r.artist() + " — " + r.track());
                t.getStyleClass().add("cell-title");
                Label d = new Label(r.searchDate());
                d.getStyleClass().add("cell-sub");
                setGraphic(new VBox(2, t, d));
            }
        });
        historyList.getSelectionModel().selectedItemProperty().addListener((o, a, r) -> {
            if (r == null) {
                historyTitle.setText("Select an entry");
                historyLyrics.clear();
            } else {
                historyTitle.setText(r.artist() + " — " + r.track());
                historyLyrics.setText(r.lyrics() == null ? "" : r.lyrics());
            }
        });

        Button refresh = new Button("Refresh");
        refresh.setOnAction(e -> loadHistory());
        Button deleteOne = new Button("Delete entry");
        deleteOne.setOnAction(e -> {
            DatabaseManager.HistoryRow r = historyList.getSelectionModel().getSelectedItem();
            if (r == null) return;
            worker.submit(() -> {
                db.deleteHistoryItem(r.id());
                loadHistory();
            });
        });
        Button clear = new Button("Clear all");
        clear.getStyleClass().add("danger");
        clear.setOnAction(e -> {
            if (historyList.getItems().isEmpty()) return;
            if (!confirm("Clear history?", "All cached lyrics from searches will be removed.")) return;
            worker.submit(() -> {
                db.clearSearchHistory();
                loadHistory();
            });
        });
        HBox buttons = new HBox(10, refresh, deleteOne, clear);

        VBox left = new VBox(12, historyList, buttons);
        VBox.setVgrow(historyList, Priority.ALWAYS);
        left.setMinWidth(300);

        historyTitle = new Label("Select an entry");
        historyTitle.getStyleClass().add("section-title");
        historyLyrics = new TextArea();
        historyLyrics.setEditable(false);
        historyLyrics.setWrapText(true);
        historyLyrics.getStyleClass().add("lyrics-area");
        VBox.setVgrow(historyLyrics, Priority.ALWAYS);
        VBox right = new VBox(10, historyTitle, historyLyrics);
        right.getStyleClass().add("card");

        SplitPane split = new SplitPane(left, right);
        split.setOrientation(Orientation.HORIZONTAL);
        split.setDividerPositions(0.38);
        VBox.setVgrow(split, Priority.ALWAYS);

        VBox root = new VBox(16, header, split);
        root.setPadding(new Insets(28, 28, 20, 28));
        return root;
    }

    // ------------------------------------------------------------- library ops

    private void addMp3() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Add MP3 files");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("MP3 Files", "*.mp3"));
        List<File> files = fc.showOpenMultipleDialog(stage);
        if (files != null) addFiles(files);
    }

    private void addFiles(List<File> files) {
        List<File> mp3s = files.stream().filter(f -> f.getName().toLowerCase().endsWith(".mp3")).toList();
        if (mp3s.isEmpty()) return;
        setStatus("Importing " + mp3s.size() + " file(s)…");

        worker.submit(() -> {
            int ok = 0;
            String lastError = null;
            for (File f : mp3s) {
                try {
                    AudioFile af = AudioFileIO.read(f);
                    Tag tag = af.getTag();

                    String fallbackTitle = f.getName().replaceFirst("(?i)\\.mp3$", "");
                    String title = getTag(tag, FieldKey.TITLE, fallbackTitle);
                    String artist = getTag(tag, FieldKey.ARTIST, "Unknown");
                    String album = getTag(tag, FieldKey.ALBUM, "Unknown");
                    String year = getTag(tag, FieldKey.YEAR, "Unknown");
                    String genre = getTag(tag, FieldKey.GENRE, "Unknown");
                    String lyrics = getTag(tag, FieldKey.LYRICS, "");

                    db.upsertSong(title, artist, album, year, genre, lyrics, f.getAbsolutePath());
                    ok++;
                } catch (Exception e) {
                    lastError = f.getName() + ": " + e.getMessage();
                }
            }
            int added = ok;
            String err = lastError;
            Platform.runLater(() -> {
                loadSongs();
                setStatus(err == null ? "Added " + added + " file(s)" : "Added " + added + ", error: " + err);
            });
        });
    }

    private void deleteSelected() {
        SongRecord s = table.getSelectionModel().getSelectedItem();
        if (s == null) {
            setStatus("Select a song to delete");
            return;
        }
        if (!confirm("Remove from library?",
                s.getArtist() + " — " + s.getTitle() + "\n\nThe MP3 file itself stays on disk.")) return;

        worker.submit(() -> {
            db.deleteSongByFilePath(s.getFilePath());
            Platform.runLater(this::loadSongs);
        });
    }

    private void showSong(SongRecord s) {
        shownSong = s;
        boolean has = s != null;
        detailLyrics.setDisable(!has);
        findLyricsBtn.setDisable(!has);
        saveLyricsBtn.setDisable(!has);
        if (!has) {
            detailTitle.setText("Select a song");
            detailSub.setText("Pick a track to see and edit its lyrics");
            detailLyrics.clear();
            return;
        }
        detailTitle.setText(s.getTitle());
        detailSub.setText(s.getArtist() + (isBlank(s.getAlbum()) || "Unknown".equals(s.getAlbum()) ? "" : "  ·  " + s.getAlbum()));
        detailLyrics.setText(s.getLyrics() == null ? "" : s.getLyrics());
    }

    private void findLyricsForSelected() {
        SongRecord s = shownSong;
        if (s == null) return;
        findLyricsBtn.setDisable(true);
        setStatus("Searching lyrics for “" + s.getTitle() + "”…");

        worker.submit(() -> {
            String artist = s.getArtist();
            String track = s.getTitle();
            String lyrics = db.getCachedLyrics(artist, track);
            String note = null;
            if (isBlank(lyrics)) {
                try {
                    GeniusApiClient.SearchResult r = geniusApi.searchTopHit(artist, track);
                    lyrics = r == null ? null : lyricsService.fetch(r.url());
                    if (r == null) note = "Not found on Genius";
                    else if (isBlank(lyrics)) note = "Lyrics not found / blocked";
                } catch (Exception ex) {
                    note = ex.getMessage();
                }
                if (!isBlank(lyrics)) {
                    db.saveSearchHistory(artist, track, lyrics);
                    loadHistory();
                }
            }
            String finalLyrics = lyrics;
            String finalNote = note;
            Platform.runLater(() -> {
                findLyricsBtn.setDisable(shownSong == null);
                if (isBlank(finalLyrics)) {
                    setStatus(finalNote == null ? "Lyrics not found" : finalNote);
                    return;
                }
                s.setLyrics(finalLyrics);
                if (shownSong == s) detailLyrics.setText(finalLyrics);
                persistLyrics(s, "Lyrics found and saved");
            });
        });
    }

    private void saveLyricsForSelected() {
        SongRecord s = shownSong;
        if (s == null) return;
        s.setLyrics(detailLyrics.getText());
        persistLyrics(s, "Lyrics saved");
    }

    private void persistLyrics(SongRecord s, String doneMessage) {
        String lyrics = safe(s.getLyrics());
        String path = s.getFilePath();
        worker.submit(() -> {
            db.updateLyrics(path, lyrics);
            String error = writeLyricsToFile(path, lyrics);
            Platform.runLater(() -> setStatus(error == null ? doneMessage : doneMessage + " (file tag: " + error + ")"));
        });
    }

    private String writeLyricsToFile(String path, String lyrics) {
        try {
            AudioFile af = AudioFileIO.read(new File(path));
            Tag tag = af.getTagOrCreateAndSetDefault();
            tag.setField(FieldKey.LYRICS, lyrics);
            af.commit();
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    private void autoSave(SongRecord s) {
        setStatus("Saving…");
        worker.submit(() -> {
            db.upsertSong(
                    safe(s.getTitle()), safe(s.getArtist()), safe(s.getAlbum()),
                    safe(s.getYear()), safe(s.getGenre()), safe(s.getLyrics()),
                    s.getFilePath());

            String error = writeTagsToFile(s);
            Platform.runLater(() -> {
                setStatus(error == null ? "Saved" : "Saved to library, tag write error: " + error);
                if (shownSong == s) showSong(s);
            });
        });
    }

    private String writeTagsToFile(SongRecord s) {
        try {
            AudioFile af = AudioFileIO.read(new File(s.getFilePath()));
            Tag tag = af.getTagOrCreateAndSetDefault();

            tag.setField(FieldKey.TITLE, safe(s.getTitle()));
            tag.setField(FieldKey.ARTIST, safe(s.getArtist()));
            tag.setField(FieldKey.ALBUM, safe(s.getAlbum()));
            tag.setField(FieldKey.YEAR, safe(s.getYear()));
            tag.setField(FieldKey.GENRE, safe(s.getGenre()));

            af.commit();
            return null;
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    // ------------------------------------------------------------ search / data

    private void searchLyrics(String artist, String track) {
        if (isBlank(artist) || isBlank(track)) {
            setStatus("Enter both artist and track");
            return;
        }
        String a = artist.trim();
        String t = track.trim();

        String cached = db.getCachedLyrics(a, t);
        if (!isBlank(cached)) {
            showSearchResult(a + " — " + t + "  (from cache)", cached);
            return;
        }

        searchBtn.setDisable(true);
        searchProgress.setVisible(true);
        searchProgress.setProgress(-1);
        resultTitle.setText("Searching…");
        searchResult.clear();
        copyBtn.setDisable(true);
        setStatus("Searching Genius…");

        worker.submit(() -> {
            try {
                GeniusApiClient.SearchResult r = geniusApi.searchTopHit(a, t);
                if (r == null) {
                    finishSearch("Nothing found", "Not found on Genius.");
                    return;
                }

                Platform.runLater(() -> setStatus("Downloading lyrics…"));
                String lyrics = lyricsService.fetch(r.url());
                if (isBlank(lyrics)) {
                    finishSearch(r.artist() + " — " + r.title(), "Lyrics not found or blocked by the site.\n\n" + r.url());
                    return;
                }

                // Only real lyrics go to the cache/history, never error messages
                db.saveSearchHistory(a, t, lyrics);
                loadHistory();
                finishSearch(r.artist() + " — " + r.title(), lyrics);
            } catch (Exception ex) {
                finishSearch("Search error", String.valueOf(ex.getMessage()));
            }
        });
    }

    private void finishSearch(String title, String text) {
        Platform.runLater(() -> {
            searchBtn.setDisable(false);
            searchProgress.setProgress(0);
            searchProgress.setVisible(false);
            showSearchResult(title, text);
        });
    }

    private void showSearchResult(String title, String text) {
        resultTitle.setText(title);
        searchResult.setText(text);
        copyBtn.setDisable(false);
        setStatus("Done");
    }

    private void loadSongs() {
        worker.submit(() -> {
            List<DatabaseManager.SongRow> rows = db.getAllSongs();
            List<SongRecord> fresh = rows.stream()
                    .map(r -> new SongRecord(r.id(), r.title(), r.artist(), r.album(), r.year(), r.genre(), r.lyrics(), r.filePath()))
                    .toList();
            Platform.runLater(() -> {
                String keep = shownSong == null ? null : shownSong.getFilePath();
                songs.setAll(fresh);
                updateLibrarySubtitle(fresh.size());
                if (keep != null) {
                    fresh.stream().filter(s -> s.getFilePath().equals(keep)).findFirst()
                            .ifPresent(s -> table.getSelectionModel().select(s));
                }
                setStatus("Library: " + fresh.size() + " song(s)");
            });
        });
    }

    private void loadHistory() {
        worker.submit(() -> {
            List<DatabaseManager.HistoryRow> rows = db.getSearchHistory();
            Platform.runLater(() -> {
                DatabaseManager.HistoryRow selected = historyList.getSelectionModel().getSelectedItem();
                historyList.getItems().setAll(rows);
                if (selected != null) {
                    rows.stream().filter(r -> r.id() == selected.id()).findFirst()
                            .ifPresent(r -> historyList.getSelectionModel().select(r));
                }
            });
        });
    }

    // ---------------------------------------------------------------- helpers

    private void updateLibrarySubtitle(int shown) {
        int total = songs.size();
        librarySubtitle.setText(total == 0 ? "Your collection is empty"
                : shown == total ? total + " song" + (total == 1 ? "" : "s")
                : shown + " of " + total + " songs");
    }

    private TableColumn<SongRecord, String> column(String name, String property, double weight,
                                                   java.util.function.BiConsumer<SongRecord, String> setter) {
        TableColumn<SongRecord, String> c = new TableColumn<>(name);
        c.setCellValueFactory(new PropertyValueFactory<>(property));
        c.setCellFactory(TextFieldTableCell.forTableColumn());
        c.setMinWidth(60);
        c.setPrefWidth(weight * 100);
        c.setOnEditCommit(e -> {
            setter.accept(e.getRowValue(), e.getNewValue());
            autoSave(e.getRowValue());
        });
        return c;
    }

    private ToggleButton navButton(String text, ToggleGroup group, Runnable onSelect) {
        ToggleButton b = new ToggleButton(text);
        b.setToggleGroup(group);
        b.getStyleClass().add("nav-button");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setOnAction(e -> {
            if (!b.isSelected()) b.setSelected(true); // keep one view always selected
            onSelect.run();
        });
        return b;
    }

    private void showOnly(StackPane stack, Node visible) {
        for (Node n : stack.getChildren()) {
            boolean show = n == visible;
            n.setVisible(show);
            n.setManaged(show);
        }
    }

    private Label pageTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("page-title");
        return l;
    }

    private Label subtitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("page-subtitle");
        return l;
    }

    private boolean confirm(String header, String content) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, content, ButtonType.OK, ButtonType.CANCEL);
        a.initOwner(stage);
        a.setTitle("Confirm");
        a.setHeaderText(header);
        a.getDialogPane().getStylesheets().add(getClass().getResource("styles.css").toExternalForm());
        return a.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private boolean hasMp3(DragEvent e) {
        return e.getDragboard().hasFiles()
                && e.getDragboard().getFiles().stream().anyMatch(f -> f.getName().toLowerCase().endsWith(".mp3"));
    }

    private void setStatus(String text) {
        if (Platform.isFxApplicationThread()) status.setText(text);
        else Platform.runLater(() -> status.setText(text));
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase().contains(needle);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private String getTag(Tag tag, FieldKey key, String fallback) {
        try {
            if (tag == null) return fallback;
            String v = tag.getFirst(key);
            return (v == null || v.isBlank()) ? fallback : v;
        } catch (Exception e) {
            return fallback;
        }
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }

    @Override
    public void stop() {
        worker.shutdownNow();
        db.close();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
