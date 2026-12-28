package com.fbflow.app.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Cookie
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fbflow.app.R
import com.fbflow.app.XFlowTab
import com.fbflow.app.ui.theme.AccentBlue
import com.fbflow.app.ui.theme.DividerSubtle
import com.fbflow.app.ui.theme.HeaderBackground
import com.fbflow.app.ui.theme.PrimaryTextWhite
import com.fbflow.app.ui.theme.SecondarySurfaceDark
import com.fbflow.app.ui.theme.SecondaryTextGray

@Composable
fun XFlowTopHeader(
  onProfileMenuClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = HeaderBackground,
    modifier = modifier.fillMaxWidth().testTag("top_header"),
  ) {
    Column {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          XLogoMark(
            modifier = Modifier.size(26.dp).testTag("header_x_logo"),
          )
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            color = PrimaryTextWhite,
            modifier = Modifier.testTag("header_app_name"),
          )
        }

        IconButton(
          onClick = onProfileMenuClick,
          modifier = Modifier.testTag("header_profile_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.AccountCircle,
            contentDescription = stringResource(R.string.cd_open_drawer),
            tint = PrimaryTextWhite,
            modifier = Modifier.size(26.dp),
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
    }
  }
}

@Composable
fun XLogoMark(modifier: Modifier = Modifier) {
  val cdLogo = stringResource(R.string.cd_x_logo)
  Canvas(modifier = modifier.semantics { contentDescription = cdLogo }) {
    val w = size.width
    val h = size.height
    val radius = w * 0.24f

    // Crisp Facebook Blue rounded badge with geometric white "f" flow mark
    drawRoundRect(
      color = AccentBlue,
      cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
      size = size,
    )
    val strokeWidth = w * 0.145f
    val fPath =
      Path().apply {
        moveTo(w * 0.56f, h * 0.88f)
        lineTo(w * 0.56f, h * 0.40f)
        quadraticTo(w * 0.56f, h * 0.22f, w * 0.74f, h * 0.22f)
      }
    drawPath(
      path = fPath,
      color = PrimaryTextWhite,
      style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )
    drawLine(
      color = PrimaryTextWhite,
      start = Offset(w * 0.36f, h * 0.52f),
      end = Offset(w * 0.74f, h * 0.52f),
      strokeWidth = strokeWidth * 0.88f,
      cap = StrokeCap.Round,
    )
  }
}

@Composable
fun XFlowBottomNavigation(
  currentTab: XFlowTab,
  onSelectHome: () -> Unit,
  onHomeDoubleTap: () -> Unit,
  onSelectCookie: () -> Unit,
  onSelectTwoFactor: () -> Unit,
  onProfileSingleTap: () -> Unit,
  onProfileDoubleTap: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = HeaderBackground,
    modifier = modifier.fillMaxWidth().testTag("bottom_navigation"),
  ) {
    Column {
      HorizontalDivider(thickness = 1.dp, color = DividerSubtle)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(68.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NavTabItem(
          label = stringResource(R.string.nav_home),
          contentDesc = stringResource(R.string.cd_nav_home),
          selectedIcon = Icons.Filled.Home,
          unselectedIcon = Icons.Outlined.Home,
          isSelected = currentTab == XFlowTab.HOME,
          testTag = "nav_tab_home",
          onSingleTap = onSelectHome,
          onDoubleTap = onHomeDoubleTap,
          modifier = Modifier.weight(1f),
        )
        NavTabItem(
          label = stringResource(R.string.nav_cookie),
          contentDesc = stringResource(R.string.cd_nav_cookie),
          selectedIcon = Icons.Filled.Cookie,
          unselectedIcon = Icons.Outlined.Cookie,
          isSelected = currentTab == XFlowTab.COOKIE,
          testTag = "nav_tab_cookie",
          onSingleTap = onSelectCookie,
          onDoubleTap = null,
          modifier = Modifier.weight(1f),
        )
        NavTabItem(
          label = stringResource(R.string.nav_two_factor),
          contentDesc = stringResource(R.string.cd_nav_two_factor),
          selectedIcon = Icons.Filled.VerifiedUser,
          unselectedIcon = Icons.Outlined.VerifiedUser,
          isSelected = currentTab == XFlowTab.TWO_FACTOR,
          testTag = "nav_tab_2fa",
          onSingleTap = onSelectTwoFactor,
          onDoubleTap = null,
          modifier = Modifier.weight(1f),
        )
        NavTabItem(
          label = stringResource(R.string.nav_profile),
          contentDesc = stringResource(R.string.cd_nav_profile),
          selectedIcon = Icons.Filled.Person,
          unselectedIcon = Icons.Outlined.Person,
          isSelected = currentTab == XFlowTab.PROFILE,
          testTag = "nav_tab_profile",
          onSingleTap = onProfileSingleTap,
          onDoubleTap = onProfileDoubleTap,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun NavTabItem(
  label: String,
  contentDesc: String,
  selectedIcon: ImageVector,
  unselectedIcon: ImageVector,
  isSelected: Boolean,
  testTag: String,
  onSingleTap: () -> Unit,
  onDoubleTap: (() -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val currentOnSingleTap by rememberUpdatedState(onSingleTap)
  val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)

  val contentColor by
    animateColorAsState(
      targetValue = if (isSelected) AccentBlue else SecondaryTextGray,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "tabContentColor",
    )
  val indicatorColor by
    animateColorAsState(
      targetValue =
        if (isSelected) SecondarySurfaceDark.copy(alpha = 0.9f) else Color.Transparent,
      animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
      label = "tabIndicatorColor",
    )

  val gestureModifier =
    if (onDoubleTap != null) {
      Modifier.pointerInput(testTag) {
          detectTapGestures(
            onPress = { offset ->
              val press = PressInteraction.Press(offset)
              interactionSource.emit(press)
              val released = tryAwaitRelease()
              interactionSource.emit(
                if (released) PressInteraction.Release(press)
                else PressInteraction.Cancel(press)
              )
            },
            onTap = { currentOnSingleTap() },
            onDoubleTap = { currentOnDoubleTap?.invoke() },
          )
        }
        .indication(interactionSource, ripple(bounded = true, color = AccentBlue))
    } else {
      Modifier.clickable(
        interactionSource = interactionSource,
        indication = ripple(bounded = true, color = AccentBlue),
        role = Role.Tab,
        onClick = { currentOnSingleTap() },
      )
    }

  Box(
    modifier =
      modifier
        .height(52.dp)
        .clip(RoundedCornerShape(16.dp))
        .then(gestureModifier)
        .semantics(mergeDescendants = true) {
          role = Role.Tab
          selected = isSelected
          contentDescription = contentDesc
          onClick {
            currentOnSingleTap()
            true
          }
        }
        .testTag(testTag),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Box(
        modifier =
          Modifier.width(56.dp)
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(indicatorColor),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = if (isSelected) selectedIcon else unselectedIcon,
          contentDescription = null,
          tint = contentColor,
          modifier = Modifier.size(22.dp),
        )
      }
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}
