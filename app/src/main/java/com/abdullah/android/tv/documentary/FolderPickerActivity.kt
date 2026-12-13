package com.abdullah.android.tv.documentary

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.io.File

class FolderPickerActivity : Activity() {

    companion object {
        const val ACTION_PICK_DIRECTORY_OI = "org.openintents.action.PICK_DIRECTORY"
        private const val EXTRA_OI_ABSOLUTE_PATH = "org.openintents.extra.ABSOLUTE_PATH"
        private const val EXTRA_OI_TITLE = "org.openintents.extra.TITLE"
        private const val REQ_PERMISSIONS = 1001

        private const val MENU_TOGGLE_ROOTS = 1
        private const val MENU_NEW_FOLDER = 2
        private const val MENU_SELECT_ALL = 3
        private const val MENU_TOGGLE_INTERNAL = 4
        private const val MENU_TOGGLE_HIDDEN = 5
        private const val MENU_TOGGLE_VIEW = 6
        private const val MENU_SORT_BY = 7
    }

    private lateinit var pickerMode: PickerMode
    private var mimeFilters: List<String> = listOf("*/*")
    private var allowMultiple: Boolean = false

    private var rootsVisible: Boolean = true
    private var showInternalStorage: Boolean = true
    private var showHiddenFiles: Boolean = false
    private var isGridView: Boolean = false
    private var sortOption: SortOption = SortOption.NAME_ASC
    private var searchQuery: String = ""

    private var roots: List<RootItem> = emptyList()
    private var activeRoot: RootItem? = null
    private var currentDir: File? = null
    private var displayedRows: List<BrowserRow> = emptyList()
    private val selectedFiles = LinkedHashSet<File>()
    private var backCallback: OnBackInvokedCallback? = null

    private lateinit var showRootsButton: ImageButton
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var searchButton: ImageButton
    private lateinit var viewToggleButton: ImageButton
    private lateinit var sortButton: ImageButton
    private lateinit var moreButton: ImageButton

    private lateinit var rootsPane: LinearLayout
    private lateinit var railDivider: View
    private lateinit var rootsListView: ListView
    private lateinit var rootsAdapter: RootsAdapter

    private lateinit var breadcrumbScroll: HorizontalScrollView
    private lateinit var breadcrumbRow: LinearLayout
    private lateinit var permissionBanner: LinearLayout
    private lateinit var grantAccessButton: Button

    private lateinit var listView: ListView
    private lateinit var gridView: GridView
    private lateinit var listAdapter: EntriesAdapter
    private lateinit var gridAdapter: EntriesAdapter
    private lateinit var emptyView: TextView

    private lateinit var bottomInfoText: TextView
    private lateinit var saveFileNameInput: EditText
    private lateinit var cancelButton: Button
    private lateinit var primaryActionButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        resolveIntentConfiguration()
        setContentView(R.layout.activity_folder_picker)
        bindViews()
        registerBackHandler()

        val initialDir = resolveInitialDirectoryFromIntent()
        refreshRootsAndSelectInitial(initialDir)

        if (!StorageHelper.hasAnyMediaPermission(this)) {
            requestRuntimePermissionsIfApplicable()
        }

        focusActiveBrowser()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        refreshRootsPreservingSelection()
        refreshDirectoryListing()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            updatePermissionBanner()
            refreshDirectoryListing()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!handleBackNavigation()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun registerBackHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback {
                handleBackNavigation()
            }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
        }
    }

    private fun handleBackNavigation(): Boolean {
        if (searchBar.visibility == View.VISIBLE) {
            toggleSearchBar(show = false)
            return true
        }
        if (canNavigateUp()) {
            navigateUp()
            return true
        }
        cancelAndFinish()
        return true
    }

    private fun resolveIntentConfiguration() {
        pickerMode = when (intent?.action) {
            Intent.ACTION_OPEN_DOCUMENT -> PickerMode.OPEN_DOCUMENT
            Intent.ACTION_GET_CONTENT -> PickerMode.GET_CONTENT
            Intent.ACTION_CREATE_DOCUMENT -> PickerMode.CREATE_DOCUMENT
            ACTION_PICK_DIRECTORY_OI -> PickerMode.PICK_DIRECTORY
            else -> PickerMode.OPEN_DOCUMENT_TREE
        }
        mimeFilters = StorageHelper.extractMimeFilters(intent)
        allowMultiple = (pickerMode == PickerMode.OPEN_DOCUMENT || pickerMode == PickerMode.GET_CONTENT) &&
            (intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true)
    }

    private fun bindViews() {
        showRootsButton = findViewById(R.id.btn_show_roots)
        searchButton = findViewById(R.id.btn_search)
        titleView = findViewById(R.id.txt_title)
        subtitleView = findViewById(R.id.txt_subtitle)
        viewToggleButton = findViewById(R.id.btn_view_toggle)
        sortButton = findViewById(R.id.btn_sort)
        moreButton = findViewById(R.id.btn_more_options)

        searchBar = findViewById(R.id.search_bar)
        searchInput = findViewById(R.id.edt_search)

        rootsPane = findViewById(R.id.roots_pane)
        railDivider = findViewById(R.id.rail_divider)
        rootsListView = findViewById(R.id.roots_list)

        breadcrumbScroll = findViewById(R.id.breadcrumb_scroll)
        breadcrumbRow = findViewById(R.id.breadcrumb_row)
        permissionBanner = findViewById(R.id.permission_banner)
        grantAccessButton = findViewById(R.id.btn_grant_access)

        listView = findViewById(R.id.list_view)
        gridView = findViewById(R.id.grid_view)
        emptyView = findViewById(R.id.txt_empty)

        bottomInfoText = findViewById(R.id.txt_bottom_info)
        saveFileNameInput = findViewById(R.id.edt_save_filename)
        cancelButton = findViewById(R.id.btn_cancel)
        primaryActionButton = findViewById(R.id.btn_primary_action)

        // Leanback focus zoom on interactive orbs & action pills
        attachLeanbackFocusZoom(showRootsButton, 1.08f)
        attachLeanbackFocusZoom(searchButton, 1.08f)
        attachLeanbackFocusZoom(viewToggleButton, 1.08f)
        attachLeanbackFocusZoom(sortButton, 1.08f)
        attachLeanbackFocusZoom(moreButton, 1.08f)
        attachLeanbackFocusZoom(grantAccessButton, 1.04f)
        attachLeanbackFocusZoom(cancelButton, 1.04f)
        attachLeanbackFocusZoom(primaryActionButton, 1.04f)

        showRootsButton.setOnClickListener { toggleRootsPane() }
        searchButton.setOnClickListener { toggleSearchBar(searchBar.visibility != View.VISIBLE) }
        viewToggleButton.setOnClickListener { toggleViewMode() }
        sortButton.setOnClickListener { showSortDialog() }
        moreButton.setOnClickListener { showMoreOptionsMenu() }
        grantAccessButton.setOnClickListener { requestStorageAccess() }
        cancelButton.setOnClickListener { cancelAndFinish() }
        primaryActionButton.setOnClickListener { confirmPrimaryAction() }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString()?.trim().orEmpty()
                refreshDirectoryListing()
            }
        })

        rootsAdapter = RootsAdapter(this)
        rootsListView.adapter = rootsAdapter
        rootsListView.itemsCanFocus = false
        rootsListView.setOnItemClickListener { _, _, position, _ ->
            selectRoot(rootsAdapter.getItem(position))
        }
        rootsListView.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                focusActiveBrowser()
                true
            } else {
                false
            }
        }

        listAdapter = EntriesAdapter(this, isGrid = false)
        listView.adapter = listAdapter
        listView.itemsCanFocus = false
        listView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            onBrowserItemActivated(listAdapter.getItem(position), fromLongClick = false)
        }
        listView.onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, position, _ ->
            onBrowserItemActivated(listAdapter.getItem(position), fromLongClick = true)
        }
        listView.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT && rootsVisible) {
                rootsListView.requestFocus()
                true
            } else {
                false
            }
        }

        gridAdapter = EntriesAdapter(this, isGrid = true)
        gridView.adapter = gridAdapter
        gridView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            onBrowserItemActivated(gridAdapter.getItem(position), fromLongClick = false)
        }
        gridView.onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, position, _ ->
            onBrowserItemActivated(gridAdapter.getItem(position), fromLongClick = true)
        }

        if (pickerMode == PickerMode.CREATE_DOCUMENT) {
            bottomInfoText.visibility = View.GONE
            saveFileNameInput.visibility = View.VISIBLE
            saveFileNameInput.setText(
                intent?.getStringExtra(Intent.EXTRA_TITLE)?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.default_save_filename)
            )
            saveFileNameInput.setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
                ) {
                    confirmPrimaryAction()
                    true
                } else {
                    false
                }
            }
        }
    }

    private fun refreshRootsAndSelectInitial(initialDir: File?) {
        roots = StorageHelper.buildRoots(this, pickerMode, mimeFilters, showInternalStorage)
        if (initialDir != null) {
            val matchingRoot = findRootForDirectory(initialDir)
            if (matchingRoot != null) {
                activeRoot = matchingRoot
                currentDir = StorageHelper.safeCanonical(initialDir)
            } else {
                activeRoot = roots.firstOrNull { it.kind == RootKind.INTERNAL_STORAGE } ?: roots.firstOrNull()
                currentDir = StorageHelper.safeCanonical(initialDir)
            }
        } else {
            activeRoot = roots.firstOrNull()
            currentDir = activeRoot?.directory
        }
        rootsAdapter.submit(roots, activeRoot?.id)
        refreshDirectoryListing()
    }

    private fun refreshRootsPreservingSelection() {
        val currentRootId = activeRoot?.id
        roots = StorageHelper.buildRoots(this, pickerMode, mimeFilters, showInternalStorage)
        activeRoot = roots.firstOrNull { it.id == currentRootId } ?: roots.firstOrNull()
        if (activeRoot?.directory != null && currentDir == null) {
            currentDir = activeRoot?.directory
        }
        rootsAdapter.submit(roots, activeRoot?.id)
    }

    private fun selectRoot(root: RootItem) {
        activeRoot = root
        selectedFiles.clear()
        currentDir = root.directory
        rootsAdapter.submit(roots, root.id)
        refreshDirectoryListing()
        focusActiveBrowser()
    }

    private fun refreshDirectoryListing() {
        val root = activeRoot
        titleView.text = currentTitle(root)
        subtitleView.text = defaultModeSubtitle()

        val rawEntries: List<DocumentEntry>
        val dir = currentDir
        val isVirtualRoot = root != null && root.directory == null && dir == null

        if (isVirtualRoot && root != null) {
            rawEntries = StorageHelper.queryVirtualRootEntries(
                this,
                root.kind,
                mimeFilters,
                showHiddenFiles
            )
            breadcrumbScroll.visibility = View.GONE
        } else if (dir != null) {
            rawEntries = loadDirectoryEntries(dir)
            renderBreadcrumbs(dir, root)
        } else {
            rawEntries = emptyList()
            breadcrumbScroll.visibility = View.GONE
        }

        val filtered = if (searchQuery.isEmpty()) {
            rawEntries
        } else {
            val q = searchQuery.lowercase()
            rawEntries.filter { it.name.lowercase().contains(q) }
        }

        val sorted = StorageHelper.sortEntries(filtered, sortOption)
        val rows = ArrayList<BrowserRow>()
        if (canNavigateUp()) {
            rows.add(BrowserRow.ParentUp)
        }
        for (entry in sorted) {
            rows.add(BrowserRow.Entry(entry))
        }
        displayedRows = rows

        listAdapter.submit(rows, selectedFiles)
        gridAdapter.submit(rows, selectedFiles)

        if (rows.isEmpty()) {
            listView.visibility = View.GONE
            gridView.visibility = View.GONE
            emptyView.text = when {
                searchQuery.isNotEmpty() -> getString(R.string.empty_search)
                dir != null && dir.listFiles() == null && !StorageHelper.hasStoragePermission(this) ->
                    getString(R.string.folder_not_readable)
                else -> getString(R.string.empty_folder)
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
            listView.visibility = if (isGridView) View.GONE else View.VISIBLE
            gridView.visibility = if (isGridView) View.VISIBLE else View.GONE
        }

        updateFooterState()
    }

    private fun loadDirectoryEntries(dir: File): List<DocumentEntry> {
        val children = dir.listFiles()
        val files: List<File> = if (children != null) {
            children.toList()
        } else if (dir == activeRoot?.directory && activeRoot?.kind == RootKind.INTERNAL_STORAGE) {
            listOf(
                Environment.DIRECTORY_DOWNLOADS,
                Environment.DIRECTORY_DOCUMENTS,
                Environment.DIRECTORY_MOVIES,
                Environment.DIRECTORY_MUSIC,
                Environment.DIRECTORY_PICTURES,
                Environment.DIRECTORY_DCIM
            ).map { Environment.getExternalStoragePublicDirectory(it) }
                .filter { it.exists() && it.isDirectory }
        } else {
            emptyList()
        }

        val entries = ArrayList<DocumentEntry>()
        for (child in files) {
            if (!showHiddenFiles && child.name.startsWith(".")) continue
            val isDir = child.isDirectory
            val mime = StorageHelper.getMimeTypeForFile(child)
            val selectable = when (pickerMode) {
                PickerMode.OPEN_DOCUMENT_TREE, PickerMode.PICK_DIRECTORY -> false
                PickerMode.OPEN_DOCUMENT, PickerMode.GET_CONTENT ->
                    !isDir && StorageHelper.matchesMimeFilters(mime, mimeFilters)
                PickerMode.CREATE_DOCUMENT -> !isDir
            }
            entries.add(
                DocumentEntry(
                    file = StorageHelper.safeCanonical(child),
                    name = child.name,
                    isDirectory = isDir,
                    mimeType = mime,
                    size = if (isDir) 0L else child.length(),
                    lastModified = child.lastModified(),
                    selectable = selectable
                )
            )
        }
        return entries
    }

    private fun onBrowserItemActivated(row: BrowserRow, fromLongClick: Boolean): Boolean {
        when (row) {
            is BrowserRow.ParentUp -> {
                if (!fromLongClick) navigateUp()
                return true
            }
            is BrowserRow.Entry -> {
                val entry = row.item
                if (entry.isDirectory) {
                    if (!fromLongClick) {
                        openDirectory(entry.file)
                    }
                    return true
                }

                if (!entry.selectable) return true

                when (pickerMode) {
                    PickerMode.OPEN_DOCUMENT, PickerMode.GET_CONTENT -> {
                        if (allowMultiple) {
                            if (!selectedFiles.add(entry.file)) {
                                selectedFiles.remove(entry.file)
                            }
                            listAdapter.submit(displayedRows, selectedFiles)
                            gridAdapter.submit(displayedRows, selectedFiles)
                            updateFooterState()
                        } else if (!fromLongClick) {
                            returnSelectedFiles(listOf(entry.file))
                        }
                    }
                    PickerMode.CREATE_DOCUMENT -> {
                        saveFileNameInput.setText(entry.name)
                        saveFileNameInput.setSelection(entry.name.length)
                    }
                    else -> Unit
                }
                return true
            }
        }
    }

    private fun renderBreadcrumbs(dir: File, root: RootItem?) {
        breadcrumbRow.removeAllViews()
        val rootDir = root?.directory
        if (rootDir == null) {
            breadcrumbScroll.visibility = View.GONE
            return
        }
        breadcrumbScroll.visibility = View.VISIBLE

        val segments = ArrayList<Pair<String, File>>()
        val rootPath = rootDir.path
        val dirPath = dir.path
        segments.add(root.label to rootDir)

        if (dirPath != rootPath && dirPath.startsWith("$rootPath${File.separator}")) {
            val rel = dirPath.substring(rootPath.length + 1)
            var accum = rootDir
            for (part in rel.split(File.separatorChar)) {
                if (part.isEmpty()) continue
                accum = File(accum, part)
                segments.add(part to accum)
            }
        }

        for ((index, segment) in segments.withIndex()) {
            if (index > 0) {
                val sep = TextView(this).apply {
                    text = "  ›  "
                    setTextColor(getColor(R.color.tv_text_secondary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                }
                breadcrumbRow.addView(sep)
            }
            val isLast = index == segments.lastIndex
            val chip = TextView(this).apply {
                text = segment.first
                setTextColor(getColor(if (isLast) R.color.tv_text_primary else R.color.tv_accent))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = if (isLast) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dp(this@FolderPickerActivity, 10), dp(this@FolderPickerActivity, 6), dp(this@FolderPickerActivity, 10), dp(this@FolderPickerActivity, 6))
                setBackgroundResource(R.drawable.bg_leanback_selector)
                isFocusable = !isLast
                isClickable = !isLast
                if (!isLast) {
                    setOnClickListener { openDirectory(segment.second) }
                }
            }
            breadcrumbRow.addView(chip)
        }
        breadcrumbScroll.post { breadcrumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun updateFooterState() {
        when (pickerMode) {
            PickerMode.OPEN_DOCUMENT_TREE, PickerMode.PICK_DIRECTORY -> {
                val path = currentDir?.absolutePath ?: ""
                bottomInfoText.text = if (path.isNotEmpty()) {
                    getString(R.string.selected_prefix, path)
                } else {
                    getString(R.string.error_no_storage)
                }
                primaryActionButton.text = getString(R.string.btn_use_folder)
                primaryActionButton.isEnabled = currentDir != null
            }
            PickerMode.OPEN_DOCUMENT, PickerMode.GET_CONTENT -> {
                val filterLabel = mimeFilters.joinToString(", ")
                bottomInfoText.text = if (selectedFiles.isEmpty()) {
                    "Filter: $filterLabel"
                } else {
                    "${selectedFiles.size} selected"
                }
                primaryActionButton.text = if (selectedFiles.isEmpty()) {
                    getString(R.string.btn_select)
                } else {
                    getString(R.string.btn_select_count, selectedFiles.size)
                }
                primaryActionButton.isEnabled = selectedFiles.isNotEmpty()
                primaryActionButton.alpha = if (selectedFiles.isNotEmpty()) 1.0f else 0.5f
            }
            PickerMode.CREATE_DOCUMENT -> {
                primaryActionButton.text = getString(R.string.btn_save)
                primaryActionButton.isEnabled = currentDir != null
            }
        }
    }

    private fun confirmPrimaryAction() {
        when (pickerMode) {
            PickerMode.OPEN_DOCUMENT_TREE, PickerMode.PICK_DIRECTORY -> confirmCurrentFolder()
            PickerMode.OPEN_DOCUMENT, PickerMode.GET_CONTENT -> {
                if (selectedFiles.isNotEmpty()) {
                    returnSelectedFiles(selectedFiles.toList())
                }
            }
            PickerMode.CREATE_DOCUMENT -> createAndReturnDocument()
        }
    }

    private fun confirmCurrentFolder() {
        val dir = currentDir ?: run {
            cancelAndFinish()
            return
        }

        val resultIntent = if (pickerMode == PickerMode.PICK_DIRECTORY) {
            Intent().apply {
                data = Uri.fromFile(dir)
                putExtra(EXTRA_OI_ABSOLUTE_PATH, dir.absolutePath)
            }
        } else {
            val docId = StorageHelper.toDocumentId(this, dir)
            val treeUri = DocumentsContract.buildTreeDocumentUri(
                StorageDocumentsProvider.AUTHORITY,
                docId
            )
            Intent().apply {
                data = treeUri
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
            }
        }

        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun returnSelectedFiles(files: List<File>) {
        if (files.isEmpty()) return
        val uris = files.map { file ->
            val docId = StorageHelper.toDocumentId(this, file)
            DocumentsContract.buildDocumentUri(StorageDocumentsProvider.AUTHORITY, docId)
        }

        val resultIntent = Intent().apply {
            data = uris.first()
            if (uris.size > 1) {
                val clip = ClipData.newUri(contentResolver, "selected_files", uris.first())
                for (i in 1 until uris.size) {
                    clip.addItem(ClipData.Item(uris[i]))
                }
                clipData = clip
            }
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun createAndReturnDocument() {
        val dir = currentDir ?: activeRoot?.directory ?: run {
            Toast.makeText(this, R.string.cannot_create_here, Toast.LENGTH_SHORT).show()
            return
        }
        val rawName = saveFileNameInput.text.toString().trim()
        if (rawName.isEmpty() || rawName == "." || rawName == ".." || rawName.contains('/')) {
            Toast.makeText(this, R.string.error_empty_name, Toast.LENGTH_SHORT).show()
            return
        }
        val target = StorageHelper.safeCanonical(File(dir, rawName))
        val ok = target.exists() || runCatching { target.createNewFile() }.getOrDefault(false)
        if (!ok) {
            Toast.makeText(this, R.string.error_create_file, Toast.LENGTH_SHORT).show()
            return
        }
        returnSelectedFiles(listOf(target))
    }

    private fun showMoreOptionsMenu() {
        val popup = PopupMenu(this, moreButton)
        val menu = popup.menu

        menu.add(
            Menu.NONE,
            MENU_TOGGLE_ROOTS,
            1,
            if (rootsVisible) R.string.menu_hide_roots else R.string.menu_show_roots
        )
        if (currentDir != null) {
            menu.add(Menu.NONE, MENU_NEW_FOLDER, 2, R.string.menu_new_folder)
        }
        if (allowMultiple) {
            val allSelectable = displayedRows.filterIsInstance<BrowserRow.Entry>()
                .filter { !it.item.isDirectory && it.item.selectable }
            val allSelected = allSelectable.isNotEmpty() && allSelectable.all { it.item.file in selectedFiles }
            menu.add(
                Menu.NONE,
                MENU_SELECT_ALL,
                3,
                if (allSelected) R.string.menu_clear_selection else R.string.menu_select_all
            )
        }
        if (pickerMode != PickerMode.OPEN_DOCUMENT_TREE && pickerMode != PickerMode.PICK_DIRECTORY) {
            menu.add(
                Menu.NONE,
                MENU_TOGGLE_INTERNAL,
                4,
                if (showInternalStorage) R.string.menu_hide_internal else R.string.menu_show_internal
            )
        }
        menu.add(
            Menu.NONE,
            MENU_TOGGLE_HIDDEN,
            5,
            if (showHiddenFiles) R.string.menu_hide_hidden else R.string.menu_show_hidden
        )
        menu.add(
            Menu.NONE,
            MENU_TOGGLE_VIEW,
            6,
            if (isGridView) R.string.menu_list_view else R.string.menu_grid_view
        )
        menu.add(Menu.NONE, MENU_SORT_BY, 7, R.string.menu_sort_by)

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_TOGGLE_ROOTS -> toggleRootsPane()
                MENU_NEW_FOLDER -> showCreateFolderDialog()
                MENU_SELECT_ALL -> toggleSelectAll()
                MENU_TOGGLE_INTERNAL -> toggleInternalStorageRoot()
                MENU_TOGGLE_HIDDEN -> toggleHiddenFiles()
                MENU_TOGGLE_VIEW -> toggleViewMode()
                MENU_SORT_BY -> showSortDialog()
            }
            true
        }
        popup.show()
    }

    private fun toggleRootsPane() {
        rootsVisible = !rootsVisible
        val vis = if (rootsVisible) View.VISIBLE else View.GONE
        rootsPane.visibility = vis
        railDivider.visibility = vis
        if (rootsVisible) {
            rootsListView.requestFocus()
        } else {
            focusActiveBrowser()
        }
    }

    private fun toggleSearchBar(show: Boolean) {
        if (show) {
            searchBar.visibility = View.VISIBLE
            searchInput.requestFocus()
        } else {
            searchInput.setText("")
            searchQuery = ""
            searchBar.visibility = View.GONE
            refreshDirectoryListing()
            focusActiveBrowser()
        }
    }

    private fun toggleViewMode() {
        isGridView = !isGridView
        viewToggleButton.setImageResource(
            if (isGridView) R.drawable.ic_view_list else R.drawable.ic_view_grid
        )
        refreshDirectoryListing()
        focusActiveBrowser()
    }

    private fun toggleInternalStorageRoot() {
        showInternalStorage = !showInternalStorage
        val wasInternal = activeRoot?.kind == RootKind.INTERNAL_STORAGE
        refreshRootsPreservingSelection()
        if (wasInternal && !showInternalStorage) {
            roots.firstOrNull()?.let { selectRoot(it) }
        }
    }

    private fun toggleHiddenFiles() {
        showHiddenFiles = !showHiddenFiles
        refreshDirectoryListing()
    }

    private fun toggleSelectAll() {
        val selectable = displayedRows.filterIsInstance<BrowserRow.Entry>()
            .map { it.item }
            .filter { !it.isDirectory && it.selectable }
        val allSelected = selectable.isNotEmpty() && selectable.all { it.file in selectedFiles }
        if (allSelected) {
            selectedFiles.clear()
        } else {
            selectable.forEach { selectedFiles.add(it.file) }
        }
        listAdapter.submit(displayedRows, selectedFiles)
        gridAdapter.submit(displayedRows, selectedFiles)
        updateFooterState()
    }

    private fun showSortDialog() {
        val options = SortOption.entries.toTypedArray()
        val labels = arrayOf(
            getString(R.string.sort_name_asc),
            getString(R.string.sort_name_desc),
            getString(R.string.sort_date_desc),
            getString(R.string.sort_date_asc),
            getString(R.string.sort_size_desc),
            getString(R.string.sort_size_asc),
            getString(R.string.sort_type_asc)
        )
        val checkedIndex = options.indexOf(sortOption).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(R.string.sort_dialog_title)
            .setSingleChoiceItems(labels, checkedIndex) { dialog, which ->
                sortOption = options[which]
                dialog.dismiss()
                refreshDirectoryListing()
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun showCreateFolderDialog() {
        val targetParent = currentDir ?: run {
            Toast.makeText(this, R.string.cannot_create_here, Toast.LENGTH_SHORT).show()
            return
        }
        val input = EditText(this).apply {
            hint = getString(R.string.dialog_new_folder_hint)
            setTextColor(getColor(R.color.tv_text_primary))
            setHintTextColor(getColor(R.color.tv_text_secondary))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(this@FolderPickerActivity, 16), dp(this@FolderPickerActivity, 14), dp(this@FolderPickerActivity, 16), dp(this@FolderPickerActivity, 14))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@FolderPickerActivity, 20), dp(this@FolderPickerActivity, 12), dp(this@FolderPickerActivity, 20), dp(this@FolderPickerActivity, 4))
            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.dialog_new_folder_title)
            .setView(container)
            .setPositiveButton(R.string.dialog_create, null)
            .setNegativeButton(R.string.btn_cancel, null)
            .create()

        dialog.setOnShowListener {
            val createBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val attemptCreate = {
                val name = input.text.toString().trim()
                if (name.isEmpty() || name == "." || name == ".." || name.contains('/')) {
                    Toast.makeText(this, R.string.error_empty_name, Toast.LENGTH_SHORT).show()
                } else {
                    val newDir = File(targetParent, name)
                    if (newDir.exists()) {
                        Toast.makeText(this, R.string.error_folder_exists, Toast.LENGTH_SHORT).show()
                    } else if (newDir.mkdirs()) {
                        dialog.dismiss()
                        openDirectory(newDir)
                    } else {
                        Toast.makeText(this, R.string.error_create_folder, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            createBtn.setOnClickListener { attemptCreate() }
            input.setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_DONE ||
                    (event != null && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
                ) {
                    attemptCreate()
                    true
                } else {
                    false
                }
            }
            input.requestFocus()
        }
        dialog.show()
    }

    private fun openDirectory(dir: File) {
        currentDir = StorageHelper.safeCanonical(dir)
        refreshDirectoryListing()
        focusActiveBrowser()
    }

    private fun canNavigateUp(): Boolean {
        val dir = currentDir ?: return false
        val rootDir = activeRoot?.directory ?: return dir.parentFile != null
        return dir.path != rootDir.path && dir.parentFile != null
    }

    private fun navigateUp() {
        if (!canNavigateUp()) return
        currentDir?.parentFile?.let { openDirectory(it) }
    }

    private fun focusActiveBrowser() {
        val target: View = when {
            isGridView && gridView.visibility == View.VISIBLE -> gridView
            !isGridView && listView.visibility == View.VISIBLE -> listView
            else -> primaryActionButton
        }
        target.post { target.requestFocus() }
    }

    private fun updatePermissionBanner() {
        val hasFull = StorageHelper.hasStoragePermission(this)
        permissionBanner.visibility = if (hasFull) View.GONE else View.VISIBLE
    }

    private fun requestRuntimePermissionsIfApplicable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
                ),
                REQ_PERMISSIONS
            )
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestPermissions(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                REQ_PERMISSIONS
            )
        }
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val packageUri = Uri.parse("package:$packageName")
            val intents = listOf(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
            )
            for (candidate in intents) {
                try {
                    startActivity(candidate)
                    return
                } catch (_: ActivityNotFoundException) {
                    // Try next fallback settings screen
                }
            }
            Toast.makeText(this, R.string.permission_unavailable, Toast.LENGTH_LONG).show()
        } else {
            requestRuntimePermissionsIfApplicable()
        }
    }

    private fun resolveInitialDirectoryFromIntent(): File? {
        val initialUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI)
        }
        return StorageHelper.parseInitialDirectory(this, initialUri ?: intent?.data)
    }

    private fun findRootForDirectory(dir: File): RootItem? {
        val canonical = StorageHelper.safeCanonical(dir)
        return roots
            .filter { it.directory != null }
            .sortedByDescending { it.directory!!.path.length }
            .firstOrNull {
                val rootPath = it.directory!!.path
                val prefix = if (rootPath.endsWith(File.separator)) rootPath else "$rootPath${File.separator}"
                canonical.path == rootPath || canonical.path.startsWith(prefix)
            }
    }

    private fun currentTitle(root: RootItem?): String {
        val dir = currentDir
        val rootDir = root?.directory
        return when {
            dir != null && rootDir != null && dir.path != rootDir.path -> dir.name
            root != null -> root.label
            else -> getString(R.string.picker_title)
        }
    }

    private fun defaultModeSubtitle(): String {
        val custom = intent?.getStringExtra(Intent.EXTRA_TITLE)
            ?: intent?.getStringExtra(EXTRA_OI_TITLE)
        if (!custom.isNullOrBlank()) return custom
        return when (pickerMode) {
            PickerMode.OPEN_DOCUMENT_TREE, PickerMode.PICK_DIRECTORY -> getString(R.string.title_select_folder)
            PickerMode.OPEN_DOCUMENT, PickerMode.GET_CONTENT ->
                getString(if (allowMultiple) R.string.title_select_files else R.string.title_select_file)
            PickerMode.CREATE_DOCUMENT -> getString(R.string.title_save_file)
        }
    }

    private fun cancelAndFinish() {
        setResult(RESULT_CANCELED)
        finish()
    }
}
