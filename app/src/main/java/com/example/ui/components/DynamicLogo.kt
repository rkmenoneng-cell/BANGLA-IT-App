package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R

@Composable
fun DynamicAppLogo(
    logoUrl: String,
    size: Dp = 36.dp,
    cornerRadius: Dp = 10.dp,
    cacheKeySalt: String = "",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        if (logoUrl.isNotBlank()) {
            val imageRequest = remember(logoUrl, cacheKeySalt) {
                val versionedUrl = if (cacheKeySalt.isNotBlank()) {
                    runCatching {
                        Uri.parse(logoUrl)
                            .buildUpon()
                            .appendQueryParameter("_v", cacheKeySalt)
                            .build()
                            .toString()
                    }.getOrDefault(logoUrl)
                } else {
                    logoUrl
                }
                val cacheKey = "${logoUrl}_$cacheKeySalt"
                ImageRequest.Builder(context)
                    .data(versionedUrl)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey)
                    .crossfade(true)
                    .build()
            }
            SubcomposeAsyncImage(
                model = imageRequest,
                contentDescription = stringResource(R.string.cd_app_logo),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = {
                    DefaultLogoImage()
                },
                loading = {
                    DefaultLogoImage()
                }
            )
        } else {
            DefaultLogoImage()
        }
    }
}

@Composable
private fun DefaultLogoImage() {
    Image(
        painter = painterResource(id = R.drawable.bangla_it_logo_1797272674773),
        contentDescription = stringResource(R.string.cd_app_logo),
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
    )
}
