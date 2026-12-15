package vn.nhom2.lokap.feature.auth

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import vn.nhom2.lokap.core.designsystem.adaptive.FormMaxWidth
import vn.nhom2.lokap.core.designsystem.adaptive.LokapAdaptivePreviews
import vn.nhom2.lokap.core.designsystem.adaptive.isLargeFont
import vn.nhom2.lokap.core.designsystem.component.*
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme
import vn.nhom2.lokap.core.navigation.navigateSingleTop
import vn.nhom2.lokap.core.navigation.popBackStackSafely
import vn.nhom2.lokap.feature.auth.setup.SetupProfileRoute
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import vn.nhom2.lokap.feature.auth.verify.VerifyEmailRoute
import vn.nhom2.lokap.feature.settings.PrivacyPolicyDialog
fun NavGraphBuilder.registerScreen(navController: NavController) {
    composable<RegisterRoute> {
        RegisterRoute(
            onNavigateToSetupProfile = {
                navController.navigate(SetupProfileRoute) { launchSingleTop = true }
            },
            onNavigateBackToLogin = {
                navController.popBackStackSafely()
            },
            onNavigateToVerifyEmail = { email ->
                navController.navigate(VerifyEmailRoute(email = email)) { launchSingleTop = true }
            }
        )
    }
}

@Composable
fun RegisterRoute(
    onNavigateToSetupProfile: () -> Unit,
    onNavigateBackToLogin: () -> Unit,
    onNavigateToVerifyEmail: (String) -> Unit,
    viewModel: RegisterViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.effect.collect { effect ->
            when (effect) {
                RegisterEffect.NavigateToSetupProfile -> onNavigateToSetupProfile()
                RegisterEffect.NavigateBackToLogin -> onNavigateBackToLogin()
                is RegisterEffect.NavigateToVerifyEmail -> onNavigateToVerifyEmail(effect.email)
            }
        }
    }

    RegisterScreen(
        uiState = uiState,
        onAction = viewModel::onAction
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RegisterScreen(
    uiState: RegisterUiState,
    onAction: (RegisterAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LokapTheme.colors
    val spacing = LokapTheme.spacing
    val wc = LokapTheme.windowClass

    var emailHadFocus by remember { mutableStateOf(false) }
    var passwordHadFocus by remember { mutableStateOf(false) }
    var confirmPasswordHadFocus by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        // Biểu mẫu rộng tối đa 480dp, căn giữa trên màn rộng
        Column(
            modifier = Modifier
                .widthIn(max = FormMaxWidth)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Vùng chạm 48dp, nền tròn vẫn 40dp
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable { onAction(RegisterAction.BackToLoginClicked) },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceHigh,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Máy hẹp, chữ lớn: chỉ hiện logo
                LokapLogo(size = 28.dp, showText = !(wc.isNarrow || isLargeFont()))

                Spacer(modifier = Modifier.size(48.dp))
            }

            Spacer(modifier = Modifier.height(spacing.md))

            if (uiState.isOffline) {
                OfflineBanner(modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(spacing.sm))
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.primarySoft,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
            ) {
                Text(
                    text = "Bước 1/2: Tài khoản & Bảo mật",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.onPrimarySoft,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            Spacer(modifier = Modifier.height(spacing.xs))

            Text(
                text = "Tạo tài khoản Lokap",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = colors.textPrimary
            )



            Spacer(modifier = Modifier.height(spacing.lg))

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.md)
                ) {

                    Column {
                        OutlinedTextField(
                            value = uiState.email,
                            onValueChange = { onAction(RegisterAction.EmailChanged(it)) },
                            label = { Text("Email đăng ký") },
                            placeholder = { Text("ví dụ: ban@lokap.vn") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Email,
                                    contentDescription = null,
                                    tint = if (uiState.emailError != null) colors.error else colors.textSecondary
                                )
                            },
                            // Kiểm tra email trùng ngay khi gõ (debounce trong RegisterViewModel)
                            trailingIcon = {
                                EmailAvailabilityTrailingIcon(availability = uiState.emailAvailability)
                            },
                            isError = uiState.emailError != null || uiState.emailAvailability == EmailAvailability.TAKEN,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            colors = lokapTextFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        emailHadFocus = true
                                    } else if (emailHadFocus) {
                                        onAction(RegisterAction.EmailFocusLost)
                                    }
                                }
                        )
                        if (uiState.emailError != null) {
                            Text(
                                text = uiState.emailError,
                                color = colors.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 4.dp)
                            )
                        }
                    }

                    Column {
                        OutlinedTextField(
                            value = uiState.password,
                            onValueChange = { onAction(RegisterAction.PasswordChanged(it)) },
                            label = { Text("Mật khẩu") },
                            placeholder = { Text("Tối thiểu 8 ký tự, có chữ và số") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = if (uiState.passwordError != null) colors.error else colors.textSecondary
                                )
                            },
                            trailingIcon = {
                                IconButton(onClick = { onAction(RegisterAction.TogglePasswordVisibility) }) {
                                    Icon(
                                        imageVector = if (uiState.isPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (uiState.isPasswordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                        tint = colors.textSecondary
                                    )
                                }
                            },
                            visualTransformation = if (uiState.isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            isError = uiState.passwordError != null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            colors = lokapTextFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        passwordHadFocus = true
                                    } else if (passwordHadFocus) {
                                        onAction(RegisterAction.PasswordFocusLost)
                                    }
                                }
                        )
                        if (uiState.passwordError != null) {
                            Text(
                                text = uiState.passwordError,
                                color = colors.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 4.dp)
                            )
                        }

                        if (uiState.password.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            PasswordStrengthBar(strength = uiState.passwordStrength)
                        }
                    }

                    Column {
                        OutlinedTextField(
                            value = uiState.confirmPassword,
                            onValueChange = { onAction(RegisterAction.ConfirmPasswordChanged(it)) },
                            label = { Text("Xác nhận mật khẩu") },
                            placeholder = { Text("Nhập lại mật khẩu ở trên") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = if (uiState.confirmPasswordError != null) colors.error else colors.textSecondary
                                )
                            },
                            trailingIcon = {
                                IconButton(onClick = { onAction(RegisterAction.ToggleConfirmPasswordVisibility) }) {
                                    Icon(
                                        imageVector = if (uiState.isConfirmPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (uiState.isConfirmPasswordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                                        tint = colors.textSecondary
                                    )
                                }
                            },
                            visualTransformation = if (uiState.isConfirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            isError = uiState.confirmPasswordError != null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { onAction(RegisterAction.SubmitClicked) }),
                            colors = lokapTextFieldColors(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        confirmPasswordHadFocus = true
                                    } else if (confirmPasswordHadFocus) {
                                        onAction(RegisterAction.ConfirmPasswordFocusLost)
                                    }
                                }
                        )
                        if (uiState.confirmPasswordError != null) {
                            Text(
                                text = uiState.confirmPasswordError,
                                color = colors.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 4.dp)
                            )
                        }
                    }

                    Column {
                        // Hai đích chạm riêng: ô đồng ý chỉ đổi trạng thái, liên kết mở bản đọc
                        // trước khi đồng ý. Chữ lớn thì liên kết tự xuống dòng.
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .semantics { contentDescription = "Đồng ý Điều khoản & Chính sách" }
                                    .toggleable(
                                        value = uiState.acceptedTerms,
                                        role = Role.Checkbox,
                                        onValueChange = { onAction(RegisterAction.AcceptedTermsChanged(it)) }
                                    )
                                    .padding(end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Checkbox(
                                        checked = uiState.acceptedTerms,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = colors.primary,
                                            checkmarkColor = colors.buttonText
                                        )
                                    )
                                }
                                Text(
                                    text = "Tôi đồng ý với",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary
                                )
                            }
                            TextButton(
                                onClick = { onAction(RegisterAction.OpenTermsClicked) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Điều khoản & Chính sách",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        textDecoration = TextDecoration.Underline
                                    ),
                                    color = colors.primaryText
                                )
                            }
                        }
                        if (uiState.termsError != null) {
                            Text(
                                text = uiState.termsError,
                                color = colors.error,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(start = 12.dp, top = 2.dp)
                            )
                        }
                    }
                }
            }

            if (uiState.serverError != null) {
                Spacer(modifier = Modifier.height(spacing.sm))
                ErrorState(
                    message = uiState.serverError,
                    onRetry = { onAction(RegisterAction.RetryClicked) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(spacing.lg))

            PinkButton(
                text = "Tiếp tục thiết lập hồ sơ",
                leadingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                onClick = { onAction(RegisterAction.SubmitClicked) },
                loading = uiState.isLoading,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(spacing.md))

            // Chữ lớn, máy hẹp: link tự xuống dòng; TextButton cho vùng chạm 48dp
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.Center,
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Đã có tài khoản?",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
                TextButton(onClick = { onAction(RegisterAction.BackToLoginClicked) }) {
                    Text(
                        text = "Đăng nhập ngay",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.primaryText
                    )
                }
            }

            Spacer(modifier = Modifier.height(spacing.xl))
        }
    }

    if (uiState.isTermsDialogOpen) {
        PrivacyPolicyDialog(onDismiss = { onAction(RegisterAction.DismissTerms) })
    }
}

@Composable
private fun PasswordStrengthBar(strength: PasswordStrength) {
    val (label, targetColor, barsFilled) = when (strength) {
        PasswordStrength.NONE -> Triple("", Color.Transparent, 0)
        PasswordStrength.WEAK -> Triple("Độ mạnh: Yếu", Color(0xFFEF4444), 1)
        PasswordStrength.MEDIUM -> Triple("Độ mạnh: Trung bình", Color(0xFFF59E0B), 2)
        PasswordStrength.STRONG -> Triple("Độ mạnh: Rất mạnh", Color(0xFF10B981), 3)
    }

    val animatedColor by animateColorAsState(targetValue = targetColor, label = "StrengthColor")

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(3) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (index < barsFilled) animatedColor else LokapTheme.colors.outline.copy(alpha = 0.25f)
                        )
                )
            }
        }
        if (label.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = animatedColor
            )
        }
    }
}

/** Biểu tượng cuối ô email: đang kiểm tra / dùng được / đã có người dùng. */
@Composable
private fun EmailAvailabilityTrailingIcon(availability: EmailAvailability) {
    when (availability) {
        EmailAvailability.IDLE -> Unit
        EmailAvailability.CHECKING -> {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(20.dp)
                    .semantics { contentDescription = "Đang kiểm tra email" },
                strokeWidth = 2.dp,
                color = LokapTheme.colors.primary
            )
        }

        EmailAvailability.AVAILABLE -> {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Email dùng được",
                tint = LokapTheme.colors.success,
                modifier = Modifier.size(30.dp)
            )
        }

        EmailAvailability.TAKEN -> {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Email đã được đăng ký",
                tint = LokapTheme.colors.error,
                modifier = Modifier.size(30.dp)
            )
        }
    }
}

@LokapAdaptivePreviews
@Composable
private fun RegisterScreenAdaptivePreview() {
    LokapTheme {
        RegisterScreen(
            uiState = RegisterUiState(email = "ban@lokap.vn"),
            onAction = {}
        )
    }
}
