import io.izzel.taboolib.gradle.*

plugins {
    id("io.izzel.taboolib")
}

taboolib {
    description {
        name("AetherItemLib")
        contributors { name("ACatNight") }
        bukkitApi("1.21")
    }
    env {
        install(Basic)
        install(Bukkit)
        install(BukkitUtil)
        install(CommandHelper)
        install(I18n)
        install(MinecraftChat)
        install(BukkitNMS)
        install(BukkitNMSItemTag)
    }
    version {
        taboolib = property("taboolibVersion").toString()
        skipKotlinRelocate = false
    }
}

dependencies {
    api(project(":item-core"))
    taboo(project(":item-core"))
    compileOnly("io.papermc.paper:paper-api:${property("paperApiVersion")}")
    compileOnly("com.google.code.gson:gson:2.11.0")
}
