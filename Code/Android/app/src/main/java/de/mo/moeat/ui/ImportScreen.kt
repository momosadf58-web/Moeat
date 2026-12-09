package de.mo.moeat.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import de.mo.moeat.R
import de.mo.moeat.core.activeMeals
import java.io.File

/** Text or images handed over by another app through the share sheet. */
internal data class SharedContent(val text: String, val photos: List<Uri>)

internal val UriListSaver = listSaver<List<Uri>, String>(save = { list -> list.map(Uri::toString) }, restore = { it.map(Uri::parse) })

@Composable
internal fun rememberPhotos(initial: List<Uri> = emptyList()) =
    rememberSaveable(stateSaver = UriListSaver) { mutableStateOf(initial) }

/** Thumbnails with remove buttons plus camera and gallery buttons, limited to [max] photos. */
@Composable
internal fun PhotoPicker(photos: List<Uri>, max: Int, change: (List<Uri>) -> Unit, openCamera: () -> Unit) {
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max)) { picked ->
        change((photos + picked).distinct().take(max))
    }
    Note(stringResource(R.string.photos_hint, number(max)))
    if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.toString() }) { uri ->
            Box {
                AsyncImage(uri, null, Modifier.size(96.dp).clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                FilledTonalIconButton({ change(photos - uri) }, Modifier.align(Alignment.TopEnd).size(32.dp)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.remove_photo), Modifier.size(18.dp))
                }
            }
        }
    }
    Flow {
        OutlinedButton(openCamera, enabled = photos.size < max) {
            Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.camera))
        }
        OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = photos.size < max) {
            Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.gallery))
        }
    }
}

/** Full screen CameraX capture into the cache. Each photo is handed over right away. */
@Composable
internal fun CameraCapture(count: Int, max: Int, taken: (Uri) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = close)
    if (!granted) {
        Page {
            Title(stringResource(R.string.camera), close)
            Note(stringResource(R.string.camera_permission))
            Button({ ask.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.allow)) }
        }
        return
    }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        val future = ProcessCameraProvider.getInstance(context)
        onDispose { if (future.isDone) runCatching { future.get().unbindAll() } }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ viewContext ->
            PreviewView(viewContext).also { view ->
                val future = ProcessCameraProvider.getInstance(viewContext)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                    }.onFailure { failed = true }
                }, ContextCompat.getMainExecutor(viewContext))
            }
        }, Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.TopStart).padding(12.dp)) {
            FilledTonalIconButton(close) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (failed) Text(stringResource(R.string.camera_error), color = Color(0xFFE08A6D))
            Text(stringResource(R.string.photos_count, number(count), number(max)), color = Color.White)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(96.dp))
                Box(Modifier.size(72.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                    .background(if (saving || count >= max) Color.Gray else Color.White)
                    .clickable(enabled = !saving && count < max) {
                        saving = true
                        val file = File(context.cacheDir, "camera/${id()}.jpg").apply { parentFile?.mkdirs() }
                        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    saving = false
                                    failed = false
                                    taken(Uri.fromFile(file))
                                }
                                override fun onError(exception: ImageCaptureException) {
                                    saving = false
                                    failed = true
                                }
                            })
                    })
                TextButton(close, Modifier.width(96.dp)) { Text(stringResource(R.string.done), color = Color.White) }
            }
        }
    }
}

@Composable
internal fun KeyHint(message: Int, openProfile: () -> Unit) {
    Panel {
        Note(stringResource(message))
        TextButton(openProfile) { Text(stringResource(R.string.to_profile)) }
    }
}

@Composable
internal fun ImportScreen(vm: AppViewModel, shared: SharedContent?, back: () -> Unit, openDraft: () -> Unit, openProfile: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var text by rememberSaveable { mutableStateOf(shared?.text.orEmpty()) }
    var photos by rememberPhotos(shared?.photos.orEmpty().take(3))
    var camera by rememberSaveable { mutableStateOf(false) }
    if (camera) {
        CameraCapture(photos.size, 3, { photos = (photos + it).take(3) }, { camera = false })
        return
    }
    Page {
        Title(stringResource(R.string.import_recipe), back)
        Field(text, { text = it }, R.string.link_or_text, lines = 4)
        // The key hint only matters once there is something to import.
        if (!vm.keyStored && (text.isNotBlank() || photos.isNotEmpty())) KeyHint(R.string.key_hint_import, openProfile)
        OutlinedButton({ clipboard.getText()?.text?.let { text = it } }) {
            Icon(Icons.Outlined.ContentPaste, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.paste))
        }
        Section(R.string.photos)
        PhotoPicker(photos, 3, { photos = it }) { camera = true }
        if (vm.busy) Status(R.string.importing)
        Button({ vm.import(text, photos) { photos = emptyList(); openDraft() } }, Modifier.fillMaxWidth(),
            enabled = !vm.busy && (text.isNotBlank() || photos.isNotEmpty())) {
            Text(stringResource(R.string.import_now))
        }
    }
}

/** Asks Gemini for a recipe idea and opens it as a draft. */
@Composable
internal fun IdeaSheet(vm: AppViewModel, close: () -> Unit, opened: () -> Unit, openProfile: () -> Unit) {
    val active = vm.state.settings.activeMeals()
    var wish by rememberSaveable { mutableStateOf("") }
    var meal by rememberSaveable { mutableStateOf(active.firstOrNull { it == "dinner" } ?: active.firstOrNull() ?: "dinner") }
    Sheet(R.string.ai_idea, { if (!vm.busy) close() }) {
        if (!vm.keyStored) KeyHint(R.string.key_hint_ai, openProfile)
        Field(wish, { wish = it }, R.string.idea_wish, lines = 2)
        Section(R.string.choose_meal)
        Flow { mealLabels.filterKeys { it in active }.forEach { (key, label) -> Chip(stringResource(label), meal == key) { meal = key } } }
        if (active.isEmpty()) Note(stringResource(R.string.no_window_meals), error = true)
        if (vm.busy) Status(R.string.idea_working)
        Button({ vm.idea(wish, meal, opened) }, enabled = !vm.busy && meal in active) { Text(stringResource(R.string.idea_generate)) }
    }
}
