package com.pocketzero.presentation.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CallSplit
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pocketzero.presentation.theme.Pz

/** Thin outlined line icons. Names are stable keys also stored on categories. */
object AppIcons {
    private val map: Map<String, ImageVector> = mapOf(
        "home" to Icons.Outlined.Home,
        "activity" to Icons.AutoMirrored.Outlined.ReceiptLong,
        "insights" to Icons.Outlined.Insights,
        "settings" to Icons.Outlined.Settings,
        "plus" to Icons.Outlined.Add,
        "search" to Icons.Outlined.Search,
        "filter" to Icons.Outlined.FilterList,
        "check" to Icons.Outlined.Check,
        "back" to Icons.AutoMirrored.Outlined.ArrowBack,
        "close" to Icons.Outlined.Close,
        "chevron" to Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        "trash" to Icons.Outlined.DeleteOutline,
        "edit" to Icons.Outlined.Edit,
        "lock" to Icons.Outlined.Lock,
        "bell" to Icons.Outlined.NotificationsNone,
        "repeat" to Icons.Outlined.Sync,
        "link" to Icons.Outlined.Link,
        "swap" to Icons.Outlined.SwapHoriz,
        "arrow_in" to Icons.AutoMirrored.Outlined.CallReceived,
        "arrow_out" to Icons.AutoMirrored.Outlined.CallMade,
        "food" to Icons.Outlined.Restaurant,
        "basket" to Icons.Outlined.LocalGroceryStore,
        "bag" to Icons.Outlined.ShoppingBag,
        "car" to Icons.Outlined.DirectionsCar,
        "fuel" to Icons.Outlined.LocalGasStation,
        "play" to Icons.Outlined.Movie,
        "bolt" to Icons.Outlined.Bolt,
        "health" to Icons.Outlined.MedicalServices,
        "plane" to Icons.Outlined.Flight,
        "book" to Icons.AutoMirrored.Outlined.MenuBook,
        "rent" to Icons.Outlined.Apartment,
        "spark" to Icons.Outlined.AutoAwesome,
        "personal" to Icons.Outlined.Spa,
        "subs" to Icons.Outlined.Subscriptions,
        "cash" to Icons.Outlined.Payments,
        "dot" to Icons.Outlined.Circle,
        "shield" to Icons.Outlined.Shield,
        "download" to Icons.Outlined.FileDownload,
        "upload" to Icons.Outlined.FileUpload,
        "flask" to Icons.Outlined.Science,
        "warning" to Icons.Outlined.WarningAmber,
        "people" to Icons.Outlined.Groups,
        "heart" to Icons.Outlined.FavoriteBorder,
        "work" to Icons.Outlined.WorkOutline,
        "camera" to Icons.Outlined.PhotoCamera,
        "info" to Icons.Outlined.Info,
        "more" to Icons.Outlined.MoreHoriz,
        "share" to Icons.Outlined.Share,
        "person_add" to Icons.Outlined.PersonAddAlt,
        "card" to Icons.Outlined.CreditCard,
        "person" to Icons.Outlined.PersonOutline,
        "archive" to Icons.Outlined.Archive,
        "history" to Icons.Outlined.History,
        "split" to Icons.Outlined.CallSplit,
        "beach" to Icons.Outlined.BeachAccess,
        "party" to Icons.Outlined.Celebration,
        "sports" to Icons.Outlined.SportsEsports,
        "calendar" to Icons.Outlined.CalendarToday,
        "bank" to Icons.Outlined.AccountBalance,
        "sms" to Icons.Outlined.Sms,
        "wallet" to Icons.Outlined.AccountBalanceWallet,
        "arrow_right" to Icons.AutoMirrored.Outlined.ArrowForward,
    )

    fun has(name: String) = map.containsKey(name)
    fun get(name: String): ImageVector = map[name] ?: Icons.Outlined.Circle
}

@Composable
fun AppIcon(name: String, modifier: Modifier = Modifier, size: Dp = 20.dp, color: Color = Pz.colors.primary) {
    Icon(AppIcons.get(name), contentDescription = null, modifier = modifier.size(size), tint = color)
}
