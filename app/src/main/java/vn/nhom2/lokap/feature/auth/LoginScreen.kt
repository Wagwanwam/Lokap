package vn.nhom2.lokap.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.coroutines.launch
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapColors
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.Route
import vn.nhom2.lokap.core.navigation.navigateClearingBackStack
import vn.nhom2.lokap.feature.auth.setup.SetupProfileRoute
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import vn.nhom2.lokap.feature.auth.verify.VerifyEmailRoute

/**
 * Màu chữ link "Quên mật khẩu?": cùng màu với link "Đăng ký ngay" trên cùng màn hình.
 * Lỗi L12: trước đây dùng primarySoft – màu nền hồng nhạt – nên ở giao diện sáng chữ gần như
 * vô hình (tương phản 1,04:1). primary đạt 2,51:1 ở giao diện sáng và 7,06:1 ở giao diện tối.
 */
internal fun forgotPasswordLinkColor(colors: LokapColors): Color = colors.primaryText

fun NavGraphBuilder.loginScreen(navController: NavController) {
    composable<LoginRoute> {
        LoginRoute(
            onNavigateToCamera = {
                navController.navigateClearingBackStack(Route.Camera)
            },
            onNavigateToSetupProfile = {
                navController.navigateClearingBackStack(SetupProfileRoute)
            },
            onNavigateToRegister = {
                navController.navigate(RegisterRoute) { launchSingleTop = true }
            },
            onNavigateToForgotPassword = {
                navController.navigate(ForgotPasswordRoute) { launchSingleTop = true }
            },
            onNavigateToVerifyEmail = { email ->
                navController.navigate(VerifyEmailRoute(email = email, resendOnOpen = true)) { launchSingleTop = true }
            }
        )
    }
}

@Composable
fun LoginRoute(
    onNavigateToCamera: () -> Unit,
    onNavigateToSetupProfile: () -> Unit,
    onNavigateToRegister: () -> Unit,
    onNavigateToForgotPassword: () -> Unit,
    onNavigateToVerifyEmail: (String) -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val googleSignIn = rememberGoogleSignInLauncher()

    LaunchedEffect(googleSignIn) {
        viewModel.effect.collect { effect ->
            when (effect) {
                LoginEffect.NavigateToCamera -> onNavigateToCamera()
                LoginEffect.NavigateToSetupProfile -> onNavigateToSetupProfile()
                LoginEffect.NavigateToRegister -> onNavigateToRegister()
                LoginEffect.NavigateToForgotPassword -> onNavigateToForgotPassword()
                is LoginEffect.NavigateToVerifyEmail -> onNavigateToVerifyEmail(effect.email)
                LoginEffect.LaunchGoogleSignIn -> launch {
                    // Màn bị huỷ giữa chừng (xoay máy…) thì vẫn báo Cancelled để nút Google hết quay
                    var result: GoogleSignInResult = GoogleSignInResult.Cancelled
                    try {
                        result = googleSignIn.launch()
                    } finally {
                        viewModel.onAction(LoginAction.GoogleSignInFinished(result))
                    }
                }
            }
        }
    }

    LoginScreen(
        uiState = uiState,
        onAction = viewModel::onAction
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(
    uiState: LoginUiState,
    onAction: (LoginAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val wc = LokapTheme.windowClass
    var emailHadFocus by remember { mutableStateOf(false) }
    var passwordHadFocus by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LokapTheme.colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LokapTheme.spacing.lg, vertical = LokapTheme.spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Biểu mẫu rộng tối đa 480dp, căn giữa trên màn rộng
        Column(
            modifier = Modifier
                .widthIn(max = FormMaxWidth)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (uiState.isOffline) {
                OfflineBanner(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))
            }

            Spacer(modifier = Modifier.height(LokapTheme.spacing.lg))

            LokapLogo(size = if (wc.isShort) 56.dp else 80.dp)

            Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))

            Text(
                text = "Lokap",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                color = LokapTheme.colors.textPrimary
            )

            Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))

            Text(
                text = "Bản đồ khoảnh khắc Việt Nam",
                style = MaterialTheme.typography.bodyMedium,
                color = LokapTheme.colors.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(LokapTheme.spacing.xl))

            OutlinedTextField(
                value = uiState.email,
                onValueChange = { onAction(LoginAction.EmailChanged(it)) },
                enabled = !uiState.isBusy,
                label = { Text("Email") },
                placeholder = { Text("email@example.com") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Email, contentDescription = null)
                },
                isError = uiState.emailError != null,
                supportingText = uiState.emailError?.let { err ->
                    { Text(text = err, color = LokapTheme.colors.error) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                shape = LokapTheme.shapes.card,
                colors = lokapTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            emailHadFocus = true
                        } else if (emailHadFocus) {
                            onAction(LoginAction.EmailFocusLost)
                        }
                    }
            )

            Spacer(modifier = Modifier.height(LokapTheme.spacing.sm))

            OutlinedTextField(
                value = uiState.password,
                onValueChange = { onAction(LoginAction.PasswordChanged(it)) },
                enabled = !uiState.isBusy,
                label = { Text("Mật khẩu") },
                placeholder = { Text("Ít nhất 8 ký tự chữ và số") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Lock, contentDescription = null)
                },
                trailingIcon = {
                    IconButton(
                        onClick = { onAction(LoginAction.TogglePasswordVisibility) },
                        enabled = !uiState.isBusy
                    ) {
                        Icon(
                            imageVector = if (uiState.isPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (uiState.isPasswordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                            tint = LokapTheme.colors.textSecondary
                        )
                    }
                },
                visualTransformation = if (uiState.isPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                isError = uiState.passwordError != null,
                supportingText = uiState.passwordError?.let { err ->
                    { Text(text = err, color = LokapTheme.colors.error) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        onAction(LoginAction.SubmitClicked)
                    }
                ),
                shape = LokapTheme.shapes.card,
                colors = lokapTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            passwordHadFocus = true
                        } else if (passwordHadFocus) {
                            onAction(LoginAction.PasswordFocusLost)
                        }
                    }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { onAction(LoginAction.ForgotPasswordClicked) },
                    enabled = !uiState.isBusy
                ) {
                    Text(
                        text = "Quên mật khẩu?",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = forgotPasswordLinkColor(LokapTheme.colors)
                    )
                }
            }

            if (uiState.serverError != null) {
                Spacer(modifier = Modifier.height(LokapTheme.spacing.xs))
                if (uiState.isOffline) {
                    ErrorState(
                        message = uiState.serverError,
                        onRetry = { onAction(LoginAction.RetryClicked) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text(
                        text = uiState.serverError,
                        style = MaterialTheme.typography.bodySmall,
                        color = LokapTheme.colors.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = LokapTheme.spacing.xs)
                    )
                }
            }

            Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

            PinkButton(
                text = "Đăng nhập",
                onClick = {
                    focusManager.clearFocus()
                    onAction(LoginAction.SubmitClicked)
                },
                enabled = !uiState.isBusy,
                loading = uiState.isLoading,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

            Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(LokapTheme.spacing.sm)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = LokapTheme.colors.outline)
                Text(
                    text = "HOẶC",
                    style = MaterialTheme.typography.labelSmall,
                    color = LokapTheme.colors.textSecondary
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = LokapTheme.colors.outline)
            }

            Spacer(modifier = Modifier.height(LokapTheme.spacing.md))

            GhostButton(
                text = "Tiếp tục với Google",
                onClick = {
                    focusManager.clearFocus()
                    onAction(LoginAction.GoogleSignInClicked)
                },
                enabled = !uiState.isBusy,
                loading = uiState.isGoogleLoading,
                leadingIcon = Icons.Default.AccountCircle,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(LokapTheme.spacing.xl))

            // Chữ lớn, máy hẹp: link tự xuống dòng; TextButton cho vùng chạm 48dp
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.Center,
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Chưa có tài khoản?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = LokapTheme.colors.textSecondary
                )
                TextButton(
                    onClick = { onAction(LoginAction.RegisterClicked) },
                    enabled = !uiState.isBusy
                ) {
                    Text(
                        text = "Đăng ký ngay",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = LokapTheme.colors.primaryText
                    )
                }
            }
        }
    }
}

@Composable
internal fun lokapTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = LokapTheme.colors.textPrimary,
    unfocusedTextColor = LokapTheme.colors.textPrimary,
    disabledTextColor = LokapTheme.colors.textTertiary,
    focusedContainerColor = LokapTheme.colors.surface,
    unfocusedContainerColor = LokapTheme.colors.surface,
    disabledContainerColor = LokapTheme.colors.surface,
    errorContainerColor = LokapTheme.colors.surface,
    focusedBorderColor = LokapTheme.colors.primary,
    unfocusedBorderColor = LokapTheme.colors.outline,
    errorBorderColor = LokapTheme.colors.error,
    focusedLabelColor = LokapTheme.colors.primaryText,
    unfocusedLabelColor = LokapTheme.colors.textSecondary,
    errorLabelColor = LokapTheme.colors.error,
    cursorColor = LokapTheme.colors.primary
)

@Preview(showBackground = true, name = "Login - Default")
@Composable
private fun LoginScreenDefaultPreview() {
    LokapTheme {
        LoginScreen(
            uiState = LoginUiState(email = "email@example.com"),
            onAction = {}
        )
    }
}

@Preview(showBackground = true, name = "Login - Validation & Server Error")
@Composable
private fun LoginScreenErrorPreview() {
    LokapTheme {
        LoginScreen(
            uiState = LoginUiState(
                email = "sai-email",
                emailTouched = true,
                emailError = "Email sai định dạng (ví dụ: ban@lokap.vn)",
                password = "123",
                passwordTouched = true,
                passwordError = "Mật khẩu phải có ít nhất 8 ký tự",
                serverError = "Email hoặc mật khẩu không đúng"
            ),
            onAction = {}
        )
    }
}

@Preview(showBackground = true, name = "Login - Offline State")
@Composable
private fun LoginScreenOfflinePreview() {
    LokapTheme {
        LoginScreen(
            uiState = LoginUiState(
                email = "email@example.com",
                password = "lokap123",
                isOffline = true,
                serverError = "Mất kết nối mạng. Vui lòng kiểm tra và thử lại."
            ),
            onAction = {}
        )
    }
}

@LokapAdaptivePreviews
@Composable
private fun LoginScreenAdaptivePreview() {
    LokapTheme {
        LoginScreen(
            uiState = LoginUiState(email = "email@example.com"),
            onAction = {}
        )
    }
}
