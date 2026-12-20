package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R

@Composable
fun VoiceShieldLogo(
    modifier: Modifier = Modifier,
    contentDescription: String? = "Voice Shield",
    contentScale: ContentScale = ContentScale.Fit
) {
    Image(
        painter = painterResource(id = R.drawable.voice_shield_logo),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale
    )
}
