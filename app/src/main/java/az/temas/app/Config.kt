package az.temas.app

object Config {
    const val BUSINESS_HOST = "business.birmarket.az"
    const val POLL_INTERVAL_MS = 3 * 60 * 1000L
    const val RENDER_WAIT_MS = 6000L
    const val TIMEOUT_MS = 45000L
    const val MIN_TEXT_LEN = 30

    val LOGIN_HINTS = listOf("login", "signin", "sign-in", "sign_in", "auth", "otp")
    val VOLATILE_REGEXES = listOf(Regex("\\d{1,2}:\\d{2}(:\\d{2})?"))

    const val DEFAULT_JS =
        "(function(){var r=document.querySelector('main')||document.body;" +
            "return JSON.stringify({u:location.href,t:(r.innerText||r.textContent||'')});})()"

    data class Tab(
        val key: String,
        val url: String,
        val menuId: Int,
        val monitored: Boolean,
        val alertText: String? = null,
        val js: String = DEFAULT_JS
    )

    val TABS = listOf(
        Tab(
            key = "orders",
            url = "https://business.birmarket.az/account/orders?state=new",
            menuId = R.id.nav_orders,
            monitored = true,
            alertText = "Sifarişlərdə dəyişiklik var"
        ),
        Tab(
            key = "products",
            url = "https://business.birmarket.az/account/products/my",
            menuId = R.id.nav_products,
            monitored = false
        ),
        Tab(
            key = "reports",
            url = "https://business.birmarket.az/account/analytics/dashboard",
            menuId = R.id.nav_reports,
            monitored = false
        ),
        Tab(
            key = "messages",
            url = "https://business.birmarket.az/account/buyer-chats",
            menuId = R.id.nav_messages,
            monitored = true,
            alertText = "Yeni mesaj var"
        )
    )

    fun tab(key: String?): Tab? = TABS.firstOrNull { it.key == key }
    fun tabByMenu(id: Int): Tab? = TABS.firstOrNull { it.menuId == id }
}