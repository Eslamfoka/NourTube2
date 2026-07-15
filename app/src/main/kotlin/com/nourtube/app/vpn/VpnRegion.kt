package com.nourtube.app.vpn

/**
 * Geographic regions offered by the External Browser's VPN control (B4). Grouping keeps the country
 * picker organized; the display names are what the UI shows as section headers.
 */
enum class VpnRegion(val displayName: String) {
    ARAB("Arab countries"),
    AFRICA("Africa"),
    ASIA("Asia"),
    EUROPE("Europe"),
    NORTH_AMERICA("North America"),
    SOUTH_AMERICA("South America"),
}

/**
 * A selectable VPN exit country. [code] is the ISO-3166 alpha-2 code (also the natural key for a real
 * server endpoint lookup -- see `VpnManager` / `NourTubeVpnService`'s plug-in points).
 */
data class VpnCountry(val name: String, val code: String, val region: VpnRegion)

/**
 * The countries offered in the VPN picker, Egypt first, covering every [VpnRegion]. This is the
 * catalog the UI drives; wiring each [VpnCountry] to a real server endpoint is the single plug-in
 * point documented on `NourTubeVpnService`.
 */
val VPN_COUNTRIES: List<VpnCountry> = listOf(
    // Arab
    VpnCountry("Egypt", "EG", VpnRegion.ARAB),
    VpnCountry("Saudi Arabia", "SA", VpnRegion.ARAB),
    VpnCountry("United Arab Emirates", "AE", VpnRegion.ARAB),
    VpnCountry("Qatar", "QA", VpnRegion.ARAB),
    VpnCountry("Kuwait", "KW", VpnRegion.ARAB),
    VpnCountry("Morocco", "MA", VpnRegion.ARAB),
    VpnCountry("Jordan", "JO", VpnRegion.ARAB),
    VpnCountry("Algeria", "DZ", VpnRegion.ARAB),
    VpnCountry("Iraq", "IQ", VpnRegion.ARAB),
    VpnCountry("Lebanon", "LB", VpnRegion.ARAB),
    // Africa
    VpnCountry("Nigeria", "NG", VpnRegion.AFRICA),
    VpnCountry("South Africa", "ZA", VpnRegion.AFRICA),
    VpnCountry("Kenya", "KE", VpnRegion.AFRICA),
    VpnCountry("Ethiopia", "ET", VpnRegion.AFRICA),
    VpnCountry("Ghana", "GH", VpnRegion.AFRICA),
    VpnCountry("Tanzania", "TZ", VpnRegion.AFRICA),
    // Asia
    VpnCountry("India", "IN", VpnRegion.ASIA),
    VpnCountry("Japan", "JP", VpnRegion.ASIA),
    VpnCountry("Singapore", "SG", VpnRegion.ASIA),
    VpnCountry("South Korea", "KR", VpnRegion.ASIA),
    VpnCountry("Indonesia", "ID", VpnRegion.ASIA),
    VpnCountry("Turkey", "TR", VpnRegion.ASIA),
    VpnCountry("Pakistan", "PK", VpnRegion.ASIA),
    // Europe
    VpnCountry("United Kingdom", "GB", VpnRegion.EUROPE),
    VpnCountry("Germany", "DE", VpnRegion.EUROPE),
    VpnCountry("France", "FR", VpnRegion.EUROPE),
    VpnCountry("Netherlands", "NL", VpnRegion.EUROPE),
    VpnCountry("Spain", "ES", VpnRegion.EUROPE),
    VpnCountry("Italy", "IT", VpnRegion.EUROPE),
    VpnCountry("Sweden", "SE", VpnRegion.EUROPE),
    VpnCountry("Switzerland", "CH", VpnRegion.EUROPE),
    // North America
    VpnCountry("United States", "US", VpnRegion.NORTH_AMERICA),
    VpnCountry("Canada", "CA", VpnRegion.NORTH_AMERICA),
    VpnCountry("Mexico", "MX", VpnRegion.NORTH_AMERICA),
    // South America
    VpnCountry("Brazil", "BR", VpnRegion.SOUTH_AMERICA),
    VpnCountry("Argentina", "AR", VpnRegion.SOUTH_AMERICA),
    VpnCountry("Chile", "CL", VpnRegion.SOUTH_AMERICA),
    VpnCountry("Colombia", "CO", VpnRegion.SOUTH_AMERICA),
)

/** [VPN_COUNTRIES] grouped by [VpnRegion], in [VpnRegion] declaration order, for a sectioned picker. */
val VPN_COUNTRIES_BY_REGION: Map<VpnRegion, List<VpnCountry>> =
    VPN_COUNTRIES.groupBy { it.region }.toSortedMap(compareBy { it.ordinal })
