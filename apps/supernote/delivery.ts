import type {LinkBridgeItem} from './protocol';

export type DeliverySnapshot = {
  filePath: string;
  page: number;
  linkIds: string[];
};
export type PendingDelivery = DeliverySnapshot & {
  phase: 'pending';
  id: string;
  url: string;
};
export type DeliveryJournal = PendingDelivery | {phase: 'saved'; id: string};

export type DeliveryDependencies = {
  readJournal(itemId: string): Promise<DeliveryJournal | null>;
  beginJournal(entry: PendingDelivery): Promise<boolean>;
  completeJournal(itemId: string): Promise<boolean>;
  /** Flush the editor, verify the destination, then read stable link IDs. */
  inspect(
    item: LinkBridgeItem,
    expected?: DeliverySnapshot,
  ): Promise<DeliverySnapshot>;
  insert(item: LinkBridgeItem, expected: DeliverySnapshot): Promise<void>;
  acknowledge(itemId: string): Promise<boolean>;
  assertActive?(): void;
};

export class LinkDeliveryError extends Error {
  constructor(
    message: string,
    readonly linkSaved: boolean,
    readonly receiptSaved: boolean,
    readonly recoveryPending: boolean,
  ) {
    super(message);
    this.name = 'LinkDeliveryError';
  }
}

export function recoveryMessage(error: LinkDeliveryError): string {
  if (error.receiptSaved) {
    return 'The link is saved. Reopen Inkhop to resend confirmation without inserting it again.';
  }
  if (error.recoveryPending) {
    return 'This delivery needs recovery. Keep or reopen the original note and page, then Retry. Inkhop will check for the existing link before inserting anything.';
  }
  return 'No delivery was confirmed. The link remains on the phone.';
}

export async function deliverLink(
  item: LinkBridgeItem,
  dependencies: DeliveryDependencies,
): Promise<{inserted: boolean}> {
  let linkSaved = false;
  let receiptSaved = false;
  let recoveryPending = false;
  let inserted = false;
  try {
    dependencies.assertActive?.();
    const journal = await dependencies.readJournal(item.id);
    if (journal && journal.id !== item.id) {
      throw new Error('Delivery journal ID mismatch.');
    }
    if (journal?.phase === 'saved') {
      linkSaved = receiptSaved = true;
    } else {
      let pending: PendingDelivery;
      let snapshot: DeliverySnapshot;
      if (journal) {
        if (
          journal.phase !== 'pending' ||
          journal.url !== item.url ||
          !Array.isArray(journal.linkIds)
        ) {
          throw new Error(
            'The delivery journal is invalid. Nothing was inserted.',
          );
        }
        recoveryPending = true;
        pending = journal;
        snapshot = await dependencies.inspect(item, pending);
      } else {
        snapshot = await dependencies.inspect(item);
        pending = {...snapshot, phase: 'pending', id: item.id, url: item.url};
        dependencies.assertActive?.();
        if (!(await dependencies.beginJournal(pending))) {
          throw new Error(
            'Could not save the recovery journal. Nothing was inserted.',
          );
        }
        recoveryPending = true;
      }

      const additions = (value: DeliverySnapshot) => {
        if (
          value.filePath !== pending.filePath ||
          value.page !== pending.page
        ) {
          throw new Error(
            'Reopen the original note and page to recover this delivery.',
          );
        }
        return value.linkIds.filter(id => !pending.linkIds.includes(id));
      };
      let added = additions(snapshot);
      if (added.length === 0) {
        dependencies.assertActive?.();
        await dependencies.insert(item, pending);
        // inspect must save successfully and read back the actual inserted element.
        snapshot = await dependencies.inspect(item, pending);
        added = additions(snapshot);
        inserted = true;
      }
      if (added.length !== 1) {
        throw new Error(
          added.length === 0
            ? 'The inserted link could not be verified. Recovery remains pending.'
            : 'More than one new matching link exists. Resolve the duplicates on the original page before retrying.',
        );
      }
      linkSaved = true;
      if (!(await dependencies.completeJournal(item.id))) {
        throw new Error(
          'The link is saved, but its receipt could not be stored. Recovery remains pending.',
        );
      }
      receiptSaved = true;
      recoveryPending = false;
    }
    dependencies.assertActive?.();
    if (!(await dependencies.acknowledge(item.id))) {
      throw new Error('The phone did not confirm receipt.');
    }
    return {inserted};
  } catch (error) {
    throw new LinkDeliveryError(
      error instanceof Error ? error.message : String(error),
      linkSaved,
      receiptSaved,
      recoveryPending,
    );
  }
}

export type DrainProgress = {
  delivered: number;
  inserted: number;
};

/**
 * Receives and delivers links until the phone reports none remaining or the
 * per-open limit is reached. `receiveAndDeliver` handles one link and returns
 * whether it was newly inserted and how many links the phone still holds.
 */
export async function drainQueue(
  receiveAndDeliver: (
    index: number,
    remaining: number,
  ) => Promise<{inserted: boolean; remaining: number}>,
  maxItems: number,
  progress: DrainProgress = {delivered: 0, inserted: 0},
): Promise<DrainProgress> {
  let remaining = 0;
  do {
    const result = await receiveAndDeliver(progress.delivered, remaining);
    progress.delivered += 1;
    if (result.inserted) {
      progress.inserted += 1;
    }
    remaining = Math.max(0, Math.floor(result.remaining));
  } while (remaining > 0 && progress.delivered < maxItems);
  return progress;
}
