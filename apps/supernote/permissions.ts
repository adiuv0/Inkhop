/** The host's permission calls, passed in so this stays testable. */
export type PermissionHost = {
  /** 0 when not granted, more when granted. */
  hasPermission(permission: string): Promise<number>;
  /** 1 for this time, 2 for always; 0 or less when refused or dismissed. */
  requestPermission(permission: string, reason?: string): Promise<number>;
};

/** Both must be listed under uses-permissions in PluginConfig.json. */
const NOTE_PERMISSIONS: Array<[permission: string, reason: string]> = [
  [
    'plugin.permission.FILE:READ',
    'Inkhop reads the open page to find a clear spot for the link.',
  ],
  [
    'plugin.permission.FILE:WRITE',
    'Inkhop adds the link to the open note and saves it.',
  ],
];

/**
 * Asks for whatever the firmware has not granted yet. Without these, reading
 * and saving the note fail on current firmware.
 */
export async function requestNoteAccess(
  host: PermissionHost,
): Promise<boolean> {
  for (const [permission, reason] of NOTE_PERMISSIONS) {
    if (
      !((await host.hasPermission(permission)) > 0) &&
      !((await host.requestPermission(permission, reason)) > 0)
    ) {
      return false;
    }
  }
  return true;
}
