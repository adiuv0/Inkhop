import {
  deliverLink,
  drainQueue,
  LinkDeliveryError,
  NotInsertedError,
  recoveryMessage,
  WrongPageError,
  type DeliveryDependencies,
  type DeliveryJournal,
  type DeliverySnapshot,
} from './delivery';
import {requireTrueResult} from './apiResult';
import type {LinkBridgeItem} from './protocol';

const item: LinkBridgeItem = {
  version: 2,
  id: 'item-1',
  url: 'https://example.com/article',
  title: 'Author, Article',
  createdAt: 1234,
};

function harness() {
  let journal: DeliveryJournal | null = null;
  const page: DeliverySnapshot = {
    filePath: '/Note/Test.note',
    page: 0,
    linkIds: [],
  };
  const calls: string[] = [];
  const deps: DeliveryDependencies = {
    readJournal: async () => journal,
    beginJournal: jest.fn(async entry => {
      calls.push('journal');
      journal = JSON.parse(JSON.stringify(entry));
      return true;
    }),
    completeJournal: jest.fn(async id => {
      calls.push('receipt');
      journal = {phase: 'saved', id};
      return true;
    }),
    abandonJournal: jest.fn(async () => {
      calls.push('abandon');
      journal = null;
      return true;
    }),
    inspect: jest.fn(async () => {
      calls.push('flushAndRead');
      return {...page, linkIds: [...page.linkIds]};
    }),
    place: jest.fn(async () => {
      calls.push('place');
    }),
    insert: jest.fn(async () => {
      calls.push('insert');
      page.linkIds.push('new-link-uuid');
    }),
    acknowledge: jest.fn(async () => {
      calls.push('ack');
      return true;
    }),
  };
  return {deps, page, calls, getJournal: () => journal};
}

it('journals before insertion and verifies the saved element before receipt and ACK', async () => {
  const h = harness();
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: true});
  expect(h.calls).toEqual([
    'flushAndRead',
    'place',
    'journal',
    'insert',
    'flushAndRead',
    'receipt',
    'ack',
  ]);
});

it('requires true, not merely a successful API envelope', () => {
  expect(() =>
    requireTrueResult({success: true, result: false}, 'Save'),
  ).toThrow('did not confirm');
  expect(() => requireTrueResult({success: true}, 'Save')).toThrow();
  expect(() =>
    requireTrueResult({success: false, result: true}, 'Save'),
  ).toThrow();
  expect(() =>
    requireTrueResult({success: true, result: true}, 'Save'),
  ).not.toThrow();
});

it('never inserts if the recovery journal cannot be saved', async () => {
  const h = harness();
  h.deps.beginJournal = async () => false;
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    linkSaved: false,
    receiptSaved: false,
  });
  expect(h.deps.insert).not.toHaveBeenCalled();
  expect(h.deps.acknowledge).not.toHaveBeenCalled();
});

it('does not acknowledge a failed save, then recovers the surviving insertion exactly once', async () => {
  const h = harness();
  let reads = 0;
  h.deps.inspect = async () => {
    if (++reads === 2) {
      requireTrueResult({success: true, result: false}, 'Save');
    }
    return {...h.page, linkIds: [...h.page.linkIds]};
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    recoveryPending: true,
    receiptSaved: false,
  });
  expect(h.deps.acknowledge).not.toHaveBeenCalled();
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: false});
  expect(h.deps.insert).toHaveBeenCalledTimes(1);
});

it('recovers receipt persistence failure without duplicating a saved link', async () => {
  const h = harness();
  const complete = h.deps.completeJournal;
  h.deps.completeJournal = async () => false;
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    linkSaved: true,
    receiptSaved: false,
    recoveryPending: true,
  });
  h.deps.completeJournal = complete;
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: false});
  expect(h.deps.insert).toHaveBeenCalledTimes(1);
});

it('resumes after a crash before insertion', async () => {
  const h = harness();
  const insert = h.deps.insert;
  h.deps.insert = async () => {
    throw new Error('interrupted');
  };
  await expect(deliverLink(item, h.deps)).rejects.toThrow('interrupted');
  h.deps.insert = insert;
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: true});
  expect(h.deps.beginJournal).toHaveBeenCalledTimes(1);
});

it('handles a lost ACK with the saved receipt even on another page', async () => {
  const h = harness();
  h.deps.acknowledge = jest.fn(async () => false);
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    receiptSaved: true,
    recoveryPending: false,
  });
  h.page.page = 10;
  h.deps.acknowledge = jest.fn(async () => true);
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: false});
  expect(h.deps.insert).toHaveBeenCalledTimes(1);
});

it('will not retry an unfinished insertion into a different note or page', async () => {
  const h = harness();
  h.deps.insert = jest.fn(async () => {
    throw new Error('interrupted');
  });
  await expect(deliverLink(item, h.deps)).rejects.toThrow();
  h.page.page = 1;
  await expect(deliverLink(item, h.deps)).rejects.toThrow(
    'original note and page',
  );
  expect(h.deps.insert).toHaveBeenCalledTimes(1);
});

it('does not tie a link to a page that has no room for it', async () => {
  const h = harness();
  const place = h.deps.place;
  h.deps.place = async () => {
    throw new Error('No clear spot');
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    message: 'No clear spot',
    recoveryPending: false,
  });
  expect(h.deps.beginJournal).not.toHaveBeenCalled();

  h.deps.place = place;
  h.page.page = 1;
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: true});
});

it('releases a link that an earlier version tied to a full page', async () => {
  const h = harness();
  await h.deps.beginJournal({
    ...h.page,
    phase: 'pending',
    id: item.id,
    url: item.url,
  });
  const place = h.deps.place;
  h.deps.place = async () => {
    throw new Error('No clear spot');
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    recoveryPending: false,
  });
  expect(h.getJournal()).toBeNull();

  h.deps.place = place;
  h.page.page = 1;
  await expect(deliverLink(item, h.deps)).resolves.toEqual({inserted: true});
});

it('releases the link when it was closed before the device was asked to insert', async () => {
  const h = harness();
  h.deps.insert = async () => {
    throw new NotInsertedError('Receiving was cancelled.');
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    recoveryPending: false,
  });
  expect(h.getJournal()).toBeNull();
});

it('keeps the link tied to its page when the journal cannot be released', async () => {
  const h = harness();
  h.deps.abandonJournal = async () => {
    throw new Error('storage');
  };
  h.deps.insert = async () => {
    throw new NotInsertedError('Receiving was cancelled.');
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    message: 'Receiving was cancelled.',
    recoveryPending: true,
  });
});

it('says where an interrupted link belongs when another page is open', async () => {
  const h = harness();
  h.page.page = 11;
  h.page.filePath = '/Note/Work/Reading.note';
  h.deps.insert = async () => {
    throw new Error('interrupted');
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    recoveryPending: true,
    elsewhere: null,
  });
  h.deps.inspect = async () => {
    throw new WrongPageError();
  };
  const error = await deliverLink(item, h.deps).catch(reason => reason);
  expect(error).toBeInstanceOf(LinkDeliveryError);
  expect(error.elsewhere).toMatchObject({id: item.id, page: 11});
  expect(recoveryMessage(error)).toContain('page 12 of “Reading.note”');
  expect(h.deps.abandonJournal).not.toHaveBeenCalled();
});

it('refuses to guess when multiple matching new elements exist', async () => {
  const h = harness();
  h.deps.insert = async () => {
    h.page.linkIds.push('a', 'b');
  };
  await expect(deliverLink(item, h.deps)).rejects.toThrow('More than one');
  expect(h.deps.acknowledge).not.toHaveBeenCalled();
});

it('does not count a preexisting link as the new insertion', async () => {
  const h = harness();
  h.page.linkIds.push('preexisting');
  await deliverLink(item, h.deps);
  expect(h.deps.insert).toHaveBeenCalledTimes(1);
  expect(h.page.linkIds).toEqual(['preexisting', 'new-link-uuid']);
});

it('refuses ACK when the inserted link cannot be read back', async () => {
  const h = harness();
  h.deps.insert = async () => {};
  await expect(deliverLink(item, h.deps)).rejects.toThrow(
    'could not be verified',
  );
  expect(h.deps.acknowledge).not.toHaveBeenCalled();
});

it('stops before any journal or insertion when cancelled', async () => {
  const h = harness();
  h.deps.assertActive = () => {
    throw new Error('cancelled');
  };
  await expect(deliverLink(item, h.deps)).rejects.toThrow('cancelled');
  expect(h.deps.insert).not.toHaveBeenCalled();
  expect(h.deps.beginJournal).not.toHaveBeenCalled();
});

it('leaves nothing behind when closed while a spot is being chosen', async () => {
  const h = harness();
  let closed = false;
  h.deps.assertActive = () => {
    if (closed) {
      throw new Error('cancelled');
    }
  };
  h.deps.place = async () => {
    closed = true;
  };
  await expect(deliverLink(item, h.deps)).rejects.toMatchObject({
    recoveryPending: false,
  });
  expect(h.deps.beginJournal).not.toHaveBeenCalled();
  expect(h.deps.insert).not.toHaveBeenCalled();
});

it('gives different recovery instructions for receipt and ACK failures', () => {
  expect(
    recoveryMessage(new LinkDeliveryError('receipt', true, false, true)),
  ).toContain('original note and page');
  expect(
    recoveryMessage(new LinkDeliveryError('ack', true, true, false)),
  ).toContain('without inserting');
});

describe('queue draining', () => {
  it('keeps receiving while the phone reports more links', async () => {
    const remainingAfter = [2, 1, 0];
    const seen: Array<[number, number]> = [];
    const result = await drainQueue(async (index, remaining) => {
      seen.push([index, remaining]);
      return {inserted: index !== 1, remaining: remainingAfter[index]};
    }, 25);

    expect(result).toEqual({delivered: 3, inserted: 2});
    expect(seen).toEqual([
      [0, 0],
      [1, 2],
      [2, 1],
    ]);
  });

  it('receives once when the phone does not report a queue', async () => {
    const receive = jest.fn(async () => ({inserted: true, remaining: 0}));
    await expect(drainQueue(receive, 25)).resolves.toEqual({
      delivered: 1,
      inserted: 1,
    });
    expect(receive).toHaveBeenCalledTimes(1);
  });

  it('stops at the per-open limit', async () => {
    const receive = jest.fn(async () => ({inserted: true, remaining: 50}));
    await expect(drainQueue(receive, 3)).resolves.toEqual({
      delivered: 3,
      inserted: 3,
    });
  });

  it('keeps the count of saved links when a later link fails', async () => {
    const progress = {delivered: 0, inserted: 0};
    await expect(
      drainQueue(
        async index => {
          if (index === 1) {
            throw new Error('timeout');
          }
          return {inserted: true, remaining: 1};
        },
        25,
        progress,
      ),
    ).rejects.toThrow('timeout');
    expect(progress).toEqual({delivered: 1, inserted: 1});
  });
});
