package com.example.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Help
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NetworkPing
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

object DynamicIconMapper {

    val availableIconKeys: List<String> = listOf(
        "router", "wifi", "speed", "ping", "game", "dns", "home", "explore", "globe",
        "tv", "video", "radio", "music", "shop", "cart", "bag", "search", "news", "pdf",
        "chat", "support", "profile", "star", "heart", "bookmark", "dashboard", "wallet",
        "notifications", "alert", "calendar", "location", "book", "photo", "camera",
        "phone", "mail", "share", "info", "help", "settings", "code", "download",
        "apps", "list", "link", "refresh", "clear_cache"
    )

    fun resolve(name: String?, selected: Boolean = true): ImageVector {
        return when (name?.trim()?.lowercase()) {
            "router", "isp", "network", "broadband" -> if (selected) Icons.Filled.Router else Icons.Outlined.Router
            "wifi", "internet" -> if (selected) Icons.Filled.Wifi else Icons.Outlined.Wifi
            "speed", "speedtest" -> if (selected) Icons.Filled.Speed else Icons.Outlined.Speed
            "ping", "latency" -> if (selected) Icons.Filled.NetworkPing else Icons.Outlined.NetworkPing
            "game", "gaming", "esports" -> if (selected) Icons.Filled.SportsEsports else Icons.Outlined.SportsEsports
            "dns", "server", "port" -> if (selected) Icons.Filled.Dns else Icons.Outlined.Dns
            "alert", "emergency", "campaign" -> if (selected) Icons.Filled.Campaign else Icons.Outlined.Campaign
            "tv", "iptv", "live" -> if (selected) Icons.Filled.Tv else Icons.Outlined.Tv
            "radio", "podcast" -> if (selected) Icons.Filled.Radio else Icons.Outlined.Radio
            "pdf", "doc", "document" -> if (selected) Icons.Filled.PictureAsPdf else Icons.Outlined.PictureAsPdf
            "home" -> if (selected) Icons.Filled.Home else Icons.Outlined.Home
            "explore", "discover" -> if (selected) Icons.Filled.Explore else Icons.Outlined.Explore
            "globe", "web", "browser" -> if (selected) Icons.Filled.Language else Icons.Outlined.Language
            "shop", "store", "storefront" -> if (selected) Icons.Filled.Storefront else Icons.Outlined.Storefront
            "cart" -> if (selected) Icons.Filled.ShoppingCart else Icons.Outlined.ShoppingCart
            "bag", "orders" -> if (selected) Icons.Filled.ShoppingBag else Icons.Outlined.ShoppingBag
            "search" -> if (selected) Icons.Filled.Search else Icons.Outlined.Search
            "news", "blog", "article" -> if (selected) Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Outlined.Article
            "video", "play", "media" -> if (selected) Icons.Filled.PlayCircle else Icons.Outlined.PlayCircle
            "music", "audio" -> if (selected) Icons.Filled.MusicNote else Icons.Outlined.MusicNote
            "chat", "message", "whatsapp" -> if (selected) Icons.AutoMirrored.Filled.Chat else Icons.AutoMirrored.Outlined.Chat
            "support", "agent" -> if (selected) Icons.Filled.SupportAgent else Icons.Outlined.SupportAgent
            "profile", "account", "user" -> if (selected) Icons.Filled.Person else Icons.Outlined.Person
            "star", "featured" -> if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder
            "heart", "favorite" -> if (selected) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
            "bookmark", "saved" -> if (selected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
            "dashboard", "analytics" -> if (selected) Icons.Filled.Dashboard else Icons.Outlined.Dashboard
            "wallet", "billing", "payment" -> if (selected) Icons.Filled.AccountBalanceWallet else Icons.Outlined.AccountBalanceWallet
            "notifications", "bell", "alerts" -> if (selected) Icons.Filled.Notifications else Icons.Outlined.Notifications
            "calendar", "event" -> if (selected) Icons.Filled.Event else Icons.Outlined.Event
            "location", "map" -> if (selected) Icons.Filled.LocationOn else Icons.Outlined.LocationOn
            "book", "education", "courses" -> if (selected) Icons.Filled.MenuBook else Icons.Outlined.MenuBook
            "photo", "gallery" -> if (selected) Icons.Filled.PhotoLibrary else Icons.Outlined.PhotoLibrary
            "camera" -> if (selected) Icons.Filled.CameraAlt else Icons.Outlined.CameraAlt
            "phone", "call" -> if (selected) Icons.Filled.Call else Icons.Outlined.Call
            "mail", "email", "contact" -> if (selected) Icons.Filled.Email else Icons.Outlined.Email
            "share" -> if (selected) Icons.Filled.Share else Icons.Outlined.Share
            "info", "about" -> if (selected) Icons.Filled.Info else Icons.Outlined.Info
            "help", "faq" -> if (selected) Icons.AutoMirrored.Filled.Help else Icons.AutoMirrored.Outlined.Help
            "settings", "gear" -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
            "code", "dev", "api" -> if (selected) Icons.Filled.Code else Icons.Outlined.Code
            "download" -> if (selected) Icons.Filled.Download else Icons.Outlined.Download
            "apps", "categories" -> if (selected) Icons.Filled.Apps else Icons.Outlined.Apps
            "list", "menu" -> if (selected) Icons.AutoMirrored.Filled.List else Icons.AutoMirrored.Outlined.List
            "refresh", "sync" -> if (selected) Icons.Filled.Refresh else Icons.Outlined.Refresh
            "clear_cache", "clean" -> if (selected) Icons.Filled.DeleteSweep else Icons.Outlined.DeleteSweep
            "whats_new", "release", "changelog", "update" -> if (selected) Icons.Filled.NewReleases else Icons.Outlined.NewReleases
            else -> if (selected) Icons.Filled.Link else Icons.Outlined.Link
        }
    }
}
