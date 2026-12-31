package me.uq.filenest

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.util.Calendar

/**
 * Returns "Good Morning", "Good Afternoon", "Good Evening", or "Good Night" based on current local hour.
 */
fun getTimeOfDayGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good Morning"
        in 12..16 -> "Good Afternoon"
        in 17..21 -> "Good Evening"
        else -> "Good Night"
    }
}

@Composable
fun OnboardingCarouselScreen(
    modifier: Modifier = Modifier,
    onSlideToContinue: () -> Unit,
    onPrivacyPolicyClick: () -> Unit,
    onBetaTesterClick: () -> Unit
) {
    val isDarkMode = LocalDarkTheme.current
    val greeting = remember { getTimeOfDayGreeting() }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp)
                .padding(top = 48.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Upper Section: Logo and Time-of-Day Welcome Header
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val logoRes = if (isDarkMode) R.drawable.filenest_dark_tp else R.drawable.filenest_light_tp
                Image(
                    painter = painterResource(id = logoRes),
                    contentDescription = "Filenest Logo",
                    modifier = Modifier.size(108.dp)
                )

                Spacer(modifier = Modifier.height(32.dp))

                Text(
                    text = "Welcome,",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Normal,
                        fontSize = 22.sp,
                        letterSpacing = 0.3.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = greeting,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 34.sp,
                        letterSpacing = 0.2.sp
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
            }

            // Middle Section: Tagline "Your Everyday Partner, Filenest"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "Your Everyday Partner, Filenest",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 17.sp,
                        letterSpacing = 0.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                )
            }

            // Bottom Section: Material 3 Expressive Continue Button + Footer Notices
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Material 3 Expressive Continue Button
                Button(
                    onClick = onSlideToContinue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Continue",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Continue"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Privacy Policy Footer Notice
                PrivacyFooterText(
                    onPrivacyPolicyClick = onPrivacyPolicyClick
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Beta Tester Option
                TextButton(
                    onClick = onBetaTesterClick
                ) {
                    Text(
                        text = "I am a Beta Tester",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Privacy Policy Footer acknowledgment notice.
 */
@Composable
private fun PrivacyFooterText(
    onPrivacyPolicyClick: () -> Unit
) {
    val annotatedString = buildAnnotatedString {
        append("By continuing you acknowledge that you have read ")
        pushStringAnnotation(tag = "PRIVACY", annotation = "privacy_policy")
        withStyle(
            style = SpanStyle(
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                textDecoration = TextDecoration.Underline
            )
        ) {
            append("privacy policy")
        }
        pop()
    }

    Text(
        text = annotatedString,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onPrivacyPolicyClick()
            }
    )
}

@Preview(showBackground = true)
@Composable
fun OnboardingWelcomeScreenPreviewLight() {
    FilenestTheme(themeMode = "LIGHT") {
        OnboardingCarouselScreen(
            onSlideToContinue = {},
            onPrivacyPolicyClick = {},
            onBetaTesterClick = {}
        )
    }
}

@Preview(showBackground = true)
@Composable
fun OnboardingWelcomeScreenPreviewDark() {
    FilenestTheme(themeMode = "DARK") {
        OnboardingCarouselScreen(
            onSlideToContinue = {},
            onPrivacyPolicyClick = {},
            onBetaTesterClick = {}
        )
    }
}
