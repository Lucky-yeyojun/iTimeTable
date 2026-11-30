# Scrolling and selection

The interaction reference is the supplied Settings screenshots and Apple's public scroll-view guidance. Screenshots establish spacing and title hierarchy; they cannot establish a measured velocity curve. No Apple implementation or third-party scrolling code is copied.

The shared vertical container keeps Android touch dispatch and accessibility. A time-based exponential deceleration replaces device-dependent fling distance. Boundary movement translates content without stretching text or rounded cards; a critically damped return removes the offset. Touch, fling and spring states stop when the container leaves the window. Reduced-motion settings disable boundary movement. Native webpage scrolling and launcher-owned widget collections remain controlled by their respective hosts.

Settings uses independent large and compact titles in one scroll coordinate system. The large title moves with the content and is clipped below the fixed navigation surface. Piecewise smooth mappings of the actual offset control the two alphas; reversing a drag immediately reverses the handoff. No timer or standalone title animation is involved. PageChromeOptions configures title sizes, collapse distance, navigation color and content insets. Other pages keep their existing title hierarchy. Page refreshes remain deferred during scrolling.

An existing MainActivity page can opt in without a second scroll container:

```kotlin
val body = insetPage(
    "页面标题",
    chrome = PageChromeOptions(largeTitle = true, collapseDistanceDp = 64),
)
// Add the page's existing rows to body. MainActivity retains its scroll position.
```

The defaults enable large titles only for Settings. The fixed chrome and scrolling body share the root's safe area; the existing glass dock remains a separate overlay.

Recycled school lists retain their native adapter and reduce friction slightly. List position is saved across page rebuilds and navigation; horizontal selection strips also defer refresh while moving. Wheels, course paging and the glass dock keep their existing role-specific gesture handling. The sheet hit test now visits only the topmost hit branch instead of traversing every overlapping descendant.

Image inputs use AndroidX PickVisualMedia ImageOnly, which opens the system photo library where available. The library supplies a document-provider fallback on older devices. Persistent wallpaper grants are retained. Non-image documents use the system document picker with Downloads as a suggested initial location; providers may choose a different location. Exported calendars use text/calendar and CSV templates use text/csv.

Wallpapers use one uniform scale to fill the viewport, preserving the photo's aspect ratio. The framing sheet supports drag, pinch zoom and center reset before saving. It retains the original image and stores optional focal coordinates and zoom in the existing Style JSON; old backups default to centered framing. The draft survives Activity recreation, cancellation preserves the previous background, and rotation recomputes placement for the new viewport. Image decoding stays off the UI thread and respects the existing bounded cache. This is a fill crop, so parts outside the viewport can be hidden; the image is never stretched to fit.

The weekly agenda uses Monday through Sunday columns, an all-day strip and an hourly scrollable grid. Calendar occurrence rules supply repeating and multi-day events; hidden occurrences are excluded and completed occurrences are gray. Overlapping timed events receive separate lanes. The time axis includes early or late events, including midnight. Tapping a column opens that day's agenda. Week navigation is calendar-based and does not depend on semester dates. App previews and supported system-generated previews use the same renderer as the actual widget.

The all-day strip shows up to three rows, using an additional-items label when needed. Short timed blocks stay inside their true time interval; full details remain available in the day's agenda. Widget collection scrolling is launcher-owned, so the app cannot replace its physics with the in-app scroll engine.

Factory creation during a service bind is deliberately lightweight. Repository initialization and row loading run only in onDataSetChanged, the system's factory data callback. Calling the synchronous loader from onCreate blocked the app main thread during a cold widget-service start; this was identified from an actual service ANR stack and removed.

Additional widget glass styling is deferred at the user's request. The existing widget surfaces remain in use.

Both pending and completed agenda events support left-swipe removal. Removing one repeated occurrence keeps the series and future occurrences. Course rows in the agenda continue to open course details and are not deleted by this gesture.

References consulted 2026-11-30:

- [Apple Scroll views](https://developer.apple.com/design/human-interface-guidelines/scroll-views)
- [WWDC25 Build a UIKit app with the new design](https://developer.apple.com/videos/play/wwdc2025/284/)
- [UIScrollView decelerationRate](https://developer.apple.com/documentation/uikit/uiscrollview/decelerationrate-swift.property)
- [UIScrollView bounces](https://developer.apple.com/documentation/uikit/uiscrollview/bounces)
- [UIScrollEdgeEffect](https://developer.apple.com/documentation/uikit/uiscrolledgeeffect)
- [Android scroll gestures](https://developer.android.com/develop/ui/views/touch-and-input/gestures/scroll)
- [Android photo picker](https://developer.android.com/training/data-storage/shared/photo-picker)
- [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)
- [RemoteViewsFactory data callbacks](https://developer.android.com/reference/android/widget/RemoteViewsService.RemoteViewsFactory)
- [ImageView.ScaleType CENTER_CROP](https://developer.android.com/reference/android/widget/ImageView.ScaleType#CENTER_CROP)

These are API and design references, not bundled code or assets. The new code and vector preview are original project source under the repository license. No additional runtime library or local software installation is required.

Reviewed device images use synthetic data: [expanded title](interaction/title-expanded.png), [title handoff](interaction/title-transition.png), [fixed compact title](interaction/title-collapsed.png), [wallpaper framing](interaction/wallpaper-framing.png), and [weekly agenda](interaction/weekly-agenda-light.png). These images document layout; dynamic checks and limitations belong to VALIDATION-2.0.0-build25.md.
