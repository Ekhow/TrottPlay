package fr.trottplay.app

import android.service.notification.NotificationListenerService

/**
 * Service vide, mais indispensable : Android n'autorise une app à piloter
 * la musique des autres apps (Spotify, Deezer...) que si elle a l'accès
 * aux notifications. Ce service sert de « badge » pour cet accès.
 */
class MediaListenerService : NotificationListenerService()
