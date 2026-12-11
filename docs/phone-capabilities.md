# Android capabilities

Use `search_capabilities` to find a capability for an installed Android package. The phone supports opening Wi-Fi and display settings and searching for a place in Google Maps when the named app resolves the intent. With Android shortcut-host access, it can also offer app shortcuts visible to that host. Each invocation asks for approval on the phone.

## Sharing a reply action

A cooperating Android app can offer the reply action for a conversation that its user selected. On Android 12 or later, the app starts the explicit `com.fullselfbrowsing.phone.shell.ReplyGrantActivity` component for an activity result, with action `com.fullselfbrowsing.phone.SHARE_REPLY_ACTION`. It passes these extras.

| Extra | Value |
| --- | --- |
| `reply_action` | A mutable broadcast PendingIntent created by the calling app, scoped to the selected conversation. Use a unique, one-use action and an explicit receiver. |
| `remote_input` | The free-form RemoteInput for that action. |
| `destination_label` | The conversation label shown to the user. |

The phone verifies the creator identity and asks the user whether to share the action. The grant expires after two minutes, ends with the paired connection, and is consumed when the phone dispatches it. A reply request shows the destination label and exact message for separate approval. The paired agent receives dispatch status. Regular third-party notification replies need a source app that implements this handoff.
