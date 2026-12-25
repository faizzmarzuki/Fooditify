package my.foodify.rider

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

private fun Context.shot():Uri=FileProvider.getUriForFile(this,"$packageName.files",File(cacheDir,"shot").apply { mkdirs() }.resolve("shot.jpg"))
/** Removes the full-size photo the camera left with us. One from the gallery is the rider's own and stays. */
fun Context.discard(photo:Uri){ if(photo.authority=="$packageName.files") contentResolver.delete(photo,null,null) }

/** Opens the phone's own camera, which needs no permission from us. */
@Composable fun camera(m:Store,done:(Uri)->Unit):()->Unit{
    val context=LocalContext.current
    val take=rememberLauncherForActivityResult(TakePicture()){ if(it) done(context.shot()) }
    return { runCatching { take.launch(context.shot()) }.onFailure { m.error="This phone has no camera app." } }
}
