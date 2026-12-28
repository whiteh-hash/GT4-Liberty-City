package com.example.data.model

enum class AppScreen {
    MAIN_MENU,
    CONTINUE_GAME,
    NEW_GAME,
    SETTINGS,
    PERFORMANCE,
    CONTROLS,
    TOUCH_EDITOR,
    ABOUT,
    DATA_MANAGER,
    DIAGNOSTICS,
    GAME,
}

enum class MainMenuItem(val screen: AppScreen?) {
    CONTINUE_GAME(AppScreen.CONTINUE_GAME),
    NEW_GAME(AppScreen.NEW_GAME),
    SETTINGS(AppScreen.SETTINGS),
    PERFORMANCE(AppScreen.PERFORMANCE),
    CONTROLS(AppScreen.CONTROLS),
    DIAGNOSTICS(AppScreen.DIAGNOSTICS),
    ABOUT(AppScreen.ABOUT),
    DATA_MANAGER(AppScreen.DATA_MANAGER),
    EXIT(null),
}
