/*
 * Copyright (c) 2026 Christians Martínez Alvarado
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.mardous.booming.util

import com.mardous.booming.BuildConfig

/**
 * Ortix Musica: gli indirizzi puntano al progetto originale solo per riconoscerne gli autori.
 * Nessun recapito di assistenza: gli autori originali non rispondono di questa versione.
 */
object Constants {
    const val AUTHOR_GITHUB_URL = "https://www.github.com/mardous"
    const val APP_GITHUB_URL = "https://www.github.com/mardous/BoomingMusic"
    const val COMMUNITY_LINK = "$APP_GITHUB_URL/wiki/Community"
    const val LICENSE_LINK = "https://www.gnu.org/licenses/gpl-3.0.html"

    const val USER_AGENT = "OrtixMusica/${BuildConfig.VERSION_NAME} (Android)"
    const val SIMPLE_USER_AGENT = "OrtixMusica/${BuildConfig.VERSION_NAME}"
}
