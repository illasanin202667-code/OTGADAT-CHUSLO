package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NeonBackground)
                ) { innerPadding ->
                    GameApp(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    )
                }
            }
        }
    }
}

// Enum to manage game phases
enum class GamePhase {
    SETUP,
    PLAYING,
    GAME_OVER
}

// Matching states for digits
enum class DigitMatch {
    CORRECT,         // Green: Correct digit and correct position
    WRONG_POSITION,  // Yellow: Correct digit but wrong position
    INCORRECT        // Gray: Digit not in secret
}

// Class representation for each feedback digit
data class GuessFeedback(
    val digit: Char,
    val match: DigitMatch
)

// Record of a single guess attempt
data class AttemptRecord(
    val attemptIndex: Int,
    val guess: String,
    val feedback: List<GuessFeedback>,
    val isTimeout: Boolean = false,
    val timeSpentSeconds: Int = 0,
    val totalTimeLimit: Int = 0
)

// Helper function to evaluate the guess against the secret number
fun evaluateGuess(guess: String, secret: String): List<GuessFeedback> {
    val feedback = MutableList(guess.length) { GuessFeedback(' ', DigitMatch.INCORRECT) }
    val secretUsed = BooleanArray(secret.length)
    val guessUsed = BooleanArray(guess.length)

    // First pass: Find exact matches (Green)
    for (i in guess.indices) {
        if (i < secret.length && guess[i] == secret[i]) {
            feedback[i] = GuessFeedback(guess[i], DigitMatch.CORRECT)
            secretUsed[i] = true
            guessUsed[i] = true
        }
    }

    // Second pass: Find wrong position matches (Yellow)
    for (i in guess.indices) {
        if (guessUsed[i]) continue
        val char = guess[i]
        for (j in secret.indices) {
            if (!secretUsed[j] && secret[j] == char) {
                feedback[i] = GuessFeedback(char, DigitMatch.WRONG_POSITION)
                secretUsed[j] = true
                guessUsed[i] = true
                break
            }
        }
        if (!guessUsed[i]) {
            feedback[i] = GuessFeedback(char, DigitMatch.INCORRECT)
        }
    }
    return feedback
}

// Helper to format a friendly Ukrainian textual explanation of the digit matches
fun getMatchingTips(feedback: List<GuessFeedback>): String {
    val exactMatches = feedback.filter { it.match == DigitMatch.CORRECT }.map { it.digit }.distinct()
    val wrongPosMatches = feedback.filter { it.match == DigitMatch.WRONG_POSITION }.map { it.digit }.distinct()

    val parts = mutableListOf<String>()
    if (exactMatches.isNotEmpty()) {
        val digitsStr = exactMatches.joinToString(", ")
        if (exactMatches.size == 1) {
            parts.add("Цифра $digitsStr на своєму місці")
        } else {
            parts.add("Цифри $digitsStr на своїх місцях")
        }
    }
    if (wrongPosMatches.isNotEmpty()) {
        val digitsStr = wrongPosMatches.joinToString(", ")
        if (wrongPosMatches.size == 1) {
            parts.add("цифра $digitsStr є в числі, але в іншому місці")
        } else {
            parts.add("цифри $digitsStr є в числі, але в інших місцях")
        }
    }

    if (parts.isEmpty()) {
        return "Жодна цифра не збіглася"
    }
    return parts.joinToString(", та ")
}

@Composable
fun GameApp(modifier: Modifier = Modifier) {
    // Game state variables
    var currentPhase by rememberSaveable { mutableStateOf(GamePhase.SETUP) }
    
    // Setup State
    var secretNumberInput by rememberSaveable { mutableStateOf("") }
    var showSecretInSetup by rememberSaveable { mutableStateOf(true) }
    var maxAttempts by rememberSaveable { mutableStateOf(5) }
    var selectedTimerLimit by rememberSaveable { mutableStateOf(30) } // Seconds. 0 means no limit.
    var hideSecretForGame by rememberSaveable { mutableStateOf(true) }

    // Active Game State
    var secretNumber by rememberSaveable { mutableStateOf("") }
    var currentGuess by rememberSaveable { mutableStateOf("") }
    var history = remember { mutableStateListOf<AttemptRecord>() }
    var attemptsRemaining by rememberSaveable { mutableStateOf(5) }
    var secondsLeftInTurn by rememberSaveable { mutableStateOf(30) }
    var isTimerRunning by rememberSaveable { mutableStateOf(false) }
    
    // Stats for Game Over Screen
    var totalTimeSpent by rememberSaveable { mutableStateOf(0) }
    var gameWon by rememberSaveable { mutableStateOf(false) }

    // Coroutine scope for animations and timer ticks
    val coroutineScope = rememberCoroutineScope()

    // Timer Ticker effect
    LaunchedEffect(isTimerRunning, secondsLeftInTurn, currentPhase) {
        if (currentPhase == GamePhase.PLAYING && isTimerRunning && selectedTimerLimit > 0) {
            if (secondsLeftInTurn > 0) {
                delay(1000L)
                secondsLeftInTurn--
                totalTimeSpent++
            } else {
                // Time runs out! Submit empty/failed guess
                val finalGuess = currentGuess.padEnd(secretNumber.length, '_')
                val feedback = evaluateGuess(finalGuess, secretNumber)
                val newRecord = AttemptRecord(
                    attemptIndex = history.size + 1,
                    guess = finalGuess,
                    feedback = feedback,
                    isTimeout = true,
                    timeSpentSeconds = selectedTimerLimit,
                    totalTimeLimit = selectedTimerLimit
                )
                history.add(newRecord)
                attemptsRemaining--
                currentGuess = ""
                
                if (attemptsRemaining <= 0) {
                    gameWon = false
                    currentPhase = GamePhase.GAME_OVER
                    isTimerRunning = false
                } else {
                    secondsLeftInTurn = selectedTimerLimit
                }
            }
        } else if (currentPhase == GamePhase.PLAYING && isTimerRunning) {
            // No timer limit but we still track total time spent
            delay(1000L)
            totalTimeSpent++
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(NeonBackground, Color(0xFF070412))
                )
            )
            .padding(16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedContent(
            targetState = currentPhase,
            transitionSpec = {
                slideInHorizontally { width -> width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> -width } + fadeOut()
            },
            label = "PhaseTransition"
        ) { phase ->
            when (phase) {
                GamePhase.SETUP -> {
                    SetupScreen(
                        secretNumber = secretNumberInput,
                        onSecretChange = { if (it.length <= 8 && it.all { char -> char.isDigit() }) secretNumberInput = it },
                        showSecret = showSecretInSetup,
                        onShowSecretToggle = { showSecretInSetup = !showSecretInSetup },
                        maxAttempts = maxAttempts,
                        onMaxAttemptsChange = { maxAttempts = it },
                        timerLimit = selectedTimerLimit,
                        onTimerLimitChange = { selectedTimerLimit = it },
                        hideSecretForGame = hideSecretForGame,
                        onHideSecretToggle = { hideSecretForGame = it },
                        onStartGame = {
                            if (secretNumberInput.isNotEmpty()) {
                                secretNumber = secretNumberInput
                                attemptsRemaining = maxAttempts
                                secondsLeftInTurn = selectedTimerLimit
                                currentGuess = ""
                                history.clear()
                                totalTimeSpent = 0
                                isTimerRunning = true
                                currentPhase = GamePhase.PLAYING
                            }
                        }
                    )
                }
                GamePhase.PLAYING -> {
                    PlayingScreen(
                        secretLength = secretNumber.length,
                        currentGuess = currentGuess,
                        onGuessChange = { if (it.length <= secretNumber.length && it.all { char -> char.isDigit() }) currentGuess = it },
                        history = history,
                        attemptsRemaining = attemptsRemaining,
                        totalAttempts = maxAttempts,
                        timerLimit = selectedTimerLimit,
                        secondsLeft = secondsLeftInTurn,
                        onSubmitGuess = {
                            if (currentGuess.length == secretNumber.length) {
                                val feedback = evaluateGuess(currentGuess, secretNumber)
                                val timeSpent = if (selectedTimerLimit > 0) selectedTimerLimit - secondsLeftInTurn else 0
                                
                                val newRecord = AttemptRecord(
                                    attemptIndex = history.size + 1,
                                    guess = currentGuess,
                                    feedback = feedback,
                                    isTimeout = false,
                                    timeSpentSeconds = timeSpent,
                                    totalTimeLimit = selectedTimerLimit
                                )
                                history.add(newRecord)
                                
                                if (currentGuess == secretNumber) {
                                    gameWon = true
                                    currentPhase = GamePhase.GAME_OVER
                                    isTimerRunning = false
                                } else {
                                    attemptsRemaining--
                                    currentGuess = ""
                                    if (attemptsRemaining <= 0) {
                                        gameWon = false
                                        currentPhase = GamePhase.GAME_OVER
                                        isTimerRunning = false
                                    } else {
                                        // Reset timer
                                        secondsLeftInTurn = selectedTimerLimit
                                    }
                                }
                            }
                        }
                    )
                }
                GamePhase.GAME_OVER -> {
                    GameOverScreen(
                        victory = gameWon,
                        secretNumber = secretNumber,
                        totalAttempts = maxAttempts,
                        attemptsUsed = maxAttempts - attemptsRemaining,
                        totalTimeSpent = totalTimeSpent,
                        history = history,
                        onPlayAgain = {
                            secretNumberInput = ""
                            currentGuess = ""
                            history.clear()
                            currentPhase = GamePhase.SETUP
                        }
                    )
                }
            }
        }
    }
}

// --- SETUP SCREEN ---
@Composable
fun SetupScreen(
    secretNumber: String,
    onSecretChange: (String) -> Unit,
    showSecret: Boolean,
    onShowSecretToggle: () -> Unit,
    maxAttempts: Int,
    onMaxAttemptsChange: (Int) -> Unit,
    timerLimit: Int,
    onTimerLimitChange: (Int) -> Unit,
    hideSecretForGame: Boolean,
    onHideSecretToggle: (Boolean) -> Unit,
    onStartGame: () -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // App header with beautiful title
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
                .border(2.dp, NeonCyan, RoundedCornerShape(16.dp))
                .background(NeonSurface.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "ТАЄМНЕ ЧИСЛО",
                    style = TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Black,
                        fontSize = 32.sp,
                        color = NeonCyan,
                        shadow = Shadow(
                            color = NeonPink,
                            offset = Offset(2f, 2f),
                            blurRadius = 8f
                        )
                    )
                )
                Text(
                    text = "Локальна дуель на одному телефоні 📱",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        // Card 1: Player 1 sets the secret
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = NeonSurface),
            border = BorderStroke(1.dp, NeonViolet.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Lock",
                        tint = NeonPink
                    )
                    Text(
                        text = "Крок 1: Загадати число",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Передайте телефон першому гравцю. Введіть секретне число для відгадування (від 1 до 8 цифр).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray
                )

                // Input Box
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextField(
                        value = secretNumber,
                        onValueChange = onSecretChange,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("secret_number_input"),
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        placeholder = {
                            Text(
                                "Наприклад, 2222",
                                color = Color.Gray,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = NeonSurfaceVariant,
                            unfocusedContainerColor = NeonSurfaceVariant.copy(alpha = 0.6f),
                            focusedIndicatorColor = NeonCyan,
                            unfocusedIndicatorColor = NeonViolet
                        )
                    )

                    IconButton(
                        onClick = onShowSecretToggle,
                        modifier = Modifier
                            .size(54.dp)
                            .background(NeonSurfaceVariant, RoundedCornerShape(8.dp))
                    ) {
                        Icon(
                            imageVector = if (showSecret) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (showSecret) "Сховати" else "Показати",
                            tint = NeonCyan
                        )
                    }
                }

                // If typing, show how many digits
                if (secretNumber.isNotEmpty()) {
                    Text(
                        text = "Довжина таємного числа: ${secretNumber.length} ${getDigitsEnding(secretNumber.length)}",
                        color = NeonCyan,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Hide secret switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(NeonSurfaceVariant.copy(alpha = 0.3f))
                        .clickable { onHideSecretToggle(!hideSecretForGame) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = hideSecretForGame,
                        onCheckedChange = onHideSecretToggle,
                        colors = CheckboxDefaults.colors(checkedColor = NeonCyan)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Надійно приховати число",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Коли розпочнеться гра, число приховається і його не можна буде побачити до кінця.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.LightGray
                        )
                    }
                }
            }
        }

        // Card 2: Settings (Attempts and timer)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = NeonSurface),
            border = BorderStroke(1.dp, NeonViolet.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "Settings",
                        tint = NeonCyan
                    )
                    Text(
                        text = "Крок 2: Налаштування гри",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Attempts setting
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Кількість спроб",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "$maxAttempts",
                            color = NeonCyan,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    Slider(
                        value = maxAttempts.toFloat(),
                        onValueChange = { onMaxAttemptsChange(it.toInt()) },
                        valueRange = 1f..15f,
                        steps = 13,
                        colors = SliderDefaults.colors(
                            thumbColor = NeonCyan,
                            activeTrackColor = NeonCyan,
                            inactiveTrackColor = DarkGrey
                        )
                    )
                }

                Divider(color = DarkGrey.copy(alpha = 0.5f))

                // Timer setting
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Таймер на одну спробу",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val timerOptions = listOf(0 to "Без ліміту", 15 to "15с", 30 to "30с", 60 to "60с", 90 to "90с")
                        timerOptions.forEach { (seconds, label) ->
                            val isSelected = timerLimit == seconds
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) NeonCyan else NeonSurfaceVariant)
                                    .border(
                                        width = 1.dp,
                                        color = if (isSelected) Color.White else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onTimerLimitChange(seconds) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) Color(0xFF0F0C20) else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Start Game Button
        Button(
            onClick = onStartGame,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("start_game_button"),
            enabled = secretNumber.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(
                containerColor = NeonPink,
                disabledContainerColor = DarkGrey
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Start",
                    tint = Color.White
                )
                Text(
                    text = "РОЗПОЧАТИ ГРУ 🎮",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = Color.White
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

// Helper ending words for Ukrainian digits count
fun getDigitsEnding(count: Int): String {
    return when (count) {
        1 -> "цифра"
        2, 3, 4 -> "цифри"
        else -> "цифр"
    }
}

// --- PLAYING SCREEN ---
@Composable
fun PlayingScreen(
    secretLength: Int,
    currentGuess: String,
    onGuessChange: (String) -> Unit,
    history: List<AttemptRecord>,
    attemptsRemaining: Int,
    totalAttempts: Int,
    timerLimit: Int,
    secondsLeft: Int,
    onSubmitGuess: () -> Unit
) {
    val listState = rememberLazyListState()

    // Scroll to the bottom of the history list when it grows
    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) {
            listState.animateScrollToItem(history.size - 1)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Status & Timer bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Attempt indicator
            Column {
                Text(
                    text = "Крок друга 🧠",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Спроба ${totalAttempts - attemptsRemaining + 1} з $totalAttempts",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.LightGray
                )
            }

            // Animated Timer badge
            if (timerLimit > 0) {
                val progress = secondsLeft.toFloat() / timerLimit.toFloat()
                val color = when {
                    progress < 0.3f -> NeonPink
                    progress < 0.6f -> NeonYellow
                    else -> NeonGreen
                }
                
                Card(
                    colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.15f)),
                    border = BorderStroke(1.dp, color),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Timer",
                            tint = color,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${secondsLeft}с",
                            color = color,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                // Unlimited time
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkGrey.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Без ліміту часу ♾️",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Row of current guess boxes
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until secretLength) {
                val hasDigit = i < currentGuess.length
                val digitChar = if (hasDigit) currentGuess[i] else ' '
                val isCurrentTarget = i == currentGuess.length

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .padding(horizontal = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isCurrentTarget) NeonSurfaceVariant else NeonSurface)
                        .border(
                            width = if (isCurrentTarget) 2.dp else 1.dp,
                            color = if (isCurrentTarget) NeonCyan else NeonViolet.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(8.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = digitChar.toString(),
                        style = TextStyle(
                            color = if (hasDigit) Color.White else Color.Transparent,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        )
                    )
                    
                    if (!hasDigit && isCurrentTarget) {
                        // Pulsing cursor underscore
                        val infiniteTransition = rememberInfiniteTransition(label = "cursor")
                        val opacity by infiniteTransition.animateFloat(
                            initialValue = 0.2f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(600, easing = LinearEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "cursorOpacity"
                        )
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height(2.dp)
                                .background(NeonCyan.copy(alpha = opacity))
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp)
                        )
                    } else if (!hasDigit) {
                        // Dot placeholder
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.25f))
                        )
                    }
                }
            }
        }

        // Subtext guiding how many digits are needed
        Text(
            text = "Введіть число з $secretLength ${getDigitsEnding(secretLength)}",
            style = MaterialTheme.typography.bodySmall,
            color = Color.LightGray.copy(alpha = 0.8f)
        )

        // Middle: History list of attempts
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, NeonSurfaceVariant, RoundedCornerShape(12.dp))
                .background(NeonSurface.copy(alpha = 0.3f))
                .padding(8.dp)
        ) {
            if (history.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = "History placeholder",
                        tint = DarkGrey,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Історія спроб порожня",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Введіть свій перший варіант!",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(history) { index, record ->
                        AttemptCard(record = record)
                    }
                }
            }
        }

        // Built-in Game Keyboard
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Numeric keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("C", "0", "⌫")
                )

                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { key ->
                            val isSpecial = key == "C" || key == "⌫"
                            val containerCol = if (isSpecial) NeonSurfaceVariant else NeonSurface
                            val textCol = if (key == "C") NeonPink else if (key == "⌫") NeonCyan else Color.White

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(containerCol)
                                    .clickable {
                                        when (key) {
                                            "C" -> onGuessChange("")
                                            "⌫" -> {
                                                if (currentGuess.isNotEmpty()) {
                                                    onGuessChange(currentGuess.dropLast(1))
                                                }
                                            }
                                            else -> {
                                                if (currentGuess.length < secretLength) {
                                                    onGuessChange(currentGuess + key)
                                                }
                                            }
                                        }
                                    }
                                    .border(1.dp, NeonViolet.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (key == "⌫") {
                                    Icon(
                                        imageVector = Icons.Default.Backspace,
                                        contentDescription = "Backspace",
                                        tint = NeonCyan,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = key,
                                        color = textCol,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // SUBMIT button
                Button(
                    onClick = onSubmitGuess,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("submit_guess_button"),
                    enabled = currentGuess.length == secretLength,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonGreen,
                        disabledContainerColor = DarkGrey
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "ВІДГАДАТИ 🚀",
                        color = if (currentGuess.length == secretLength) Color(0xFF0F0C20) else Color.White.copy(alpha = 0.5f),
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

// --- HISTORY ATTEMPT CARD ---
@Composable
fun AttemptCard(record: AttemptRecord) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = NeonSurface),
        border = BorderStroke(1.dp, NeonSurfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(NeonViolet),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${record.attemptIndex}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Спроба друга",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (record.isTimeout) {
                    Text(
                        text = "Час вийшов! ⏱️",
                        color = NeonPink,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold
                    )
                } else if (record.totalTimeLimit > 0) {
                    Text(
                        text = "за ${record.timeSpentSeconds}с",
                        color = Color.Gray,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // Guess row styled like blocks
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                record.feedback.forEach { feed ->
                    val blockBg = when (feed.match) {
                        DigitMatch.CORRECT -> NeonGreen
                        DigitMatch.WRONG_POSITION -> NeonYellow
                        DigitMatch.INCORRECT -> NeonSurfaceVariant
                    }
                    
                    val textCol = when (feed.match) {
                        DigitMatch.CORRECT -> Color(0xFF0F0C20)
                        DigitMatch.WRONG_POSITION -> Color(0xFF0F0C20)
                        DigitMatch.INCORRECT -> Color.White
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(blockBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = feed.digit.toString(),
                            color = textCol,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Short text counter: e.g. "2 на місці"
                val correctCount = record.feedback.count { it.match == DigitMatch.CORRECT }
                val wrongPosCount = record.feedback.count { it.match == DigitMatch.WRONG_POSITION }
                
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (correctCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(NeonGreen.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "✓ $correctCount на місці",
                                color = NeonGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (wrongPosCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(NeonYellow.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "↔ $wrongPosCount зміщено",
                                color = NeonYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Verbal Ukrainian tip below (e.g. "Цифра 2 на своєму місці")
            val explanation = getMatchingTips(record.feedback)
            Text(
                text = explanation,
                style = MaterialTheme.typography.labelSmall,
                color = if (record.feedback.any { it.match != DigitMatch.INCORRECT }) NeonCyan else Color.Gray,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

// --- GAME OVER SCREEN ---
@Composable
fun GameOverScreen(
    victory: Boolean,
    secretNumber: String,
    totalAttempts: Int,
    attemptsUsed: Int,
    totalTimeSpent: Int,
    history: List<AttemptRecord>,
    onPlayAgain: () -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Large Victory or Defeat Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .border(
                    width = 2.dp,
                    color = if (victory) NeonGreen else NeonPink,
                    shape = RoundedCornerShape(16.dp)
                )
                .background(NeonSurface.copy(alpha = 0.6f))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (victory) "ПЕРЕМОГА! 🎉" else "СПРОБИ ВИЧЕРПАНО! 😢",
                    style = TextStyle(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        color = if (victory) NeonGreen else NeonPink,
                        textAlign = TextAlign.Center,
                        shadow = Shadow(
                            color = if (victory) NeonCyan else NeonViolet,
                            offset = Offset(2f, 2f),
                            blurRadius = 6f
                        )
                    )
                )
                
                Text(
                    text = if (victory) "Друг відгадав таємне число! Відмінна інтуїція!" else "Цього разу відгадати не вдалося. Спробуйте ще раз!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        // REVEAL CARD - Secret Number
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = NeonSurface),
            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Загадане число було:",
                    color = Color.LightGray,
                    style = MaterialTheme.typography.bodyMedium
                )

                // Render the revealed number in gorgeous large glowing neon digit blocks
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    secretNumber.forEach { digit ->
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(NeonCyan.copy(alpha = 0.1f))
                                .border(2.dp, NeonCyan, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = digit.toString(),
                                style = TextStyle(
                                    color = NeonCyan,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Black,
                                    shadow = Shadow(
                                        color = NeonCyan,
                                        blurRadius = 4f
                                    )
                                )
                            )
                        }
                    }
                }
            }
        }

        // Stats summary card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = NeonSurface),
            border = BorderStroke(1.dp, NeonViolet.copy(alpha = 0.3f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Статистика гри 📊",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )

                // Stat Row 1
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Використано спроб", color = Color.LightGray)
                    Text(
                        text = "$attemptsUsed з $totalAttempts",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                Divider(color = DarkGrey.copy(alpha = 0.3f))

                // Stat Row 2
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Загальний час гри", color = Color.LightGray)
                    Text(
                        text = "${totalTimeSpent}с",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }

                Divider(color = DarkGrey.copy(alpha = 0.3f))

                // Stat Row 3
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Сер. час на спробу", color = Color.LightGray)
                    val avgTime = if (attemptsUsed > 0) totalTimeSpent / attemptsUsed else 0
                    Text(
                        text = "${avgTime}с / спробу",
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Compact history recap
        if (history.isNotEmpty()) {
            Text(
                text = "Перебіг гри 🔍",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Start)
            )
            
            history.forEach { record ->
                AttemptCard(record = record)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Play Again Button
        Button(
            onClick = onPlayAgain,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("play_again_button"),
            colors = ButtonDefaults.buttonColors(containerColor = NeonGreen),
            shape = RoundedCornerShape(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh",
                    tint = Color(0xFF0F0C20)
                )
                Text(
                    text = "ГРАТИ ЗНОВУ 🔄",
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp,
                    color = Color(0xFF0F0C20)
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

// Keep a simple Greeting wrapper for screenshot tests if required, making it robust against build problems
@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NeonBackground),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = "Привіт, $name!", color = NeonCyan, style = MaterialTheme.typography.headlineLarge)
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = "Ласкаво просимо в гру Таємне Число!", color = Color.White)
        }
    }
}
