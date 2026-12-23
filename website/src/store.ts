import { openWallet, transition, type Wallet, type Command } from './wallet'

// A read/write transaction serializes tabs. A stale confirmation must be reviewed again.
let connection: Promise<IDBDatabase> | undefined
function database() {
  return connection ??= new Promise<IDBDatabase>((resolve,reject) => {
    const request = indexedDB.open('relay-browser-demo', 1)
    request.onupgradeneeded = () => request.result.createObjectStore('simulation')
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(Error('Allow browser storage to open this demo wallet.'))
  })
}

export async function transact(action?: Command, revision?: number): Promise<Wallet> {
  const db = await database()
  return new Promise((resolve,reject) => {
    const tx = db.transaction('simulation', 'readwrite')
    const store = tx.objectStore('simulation')
    const read = store.get('wallet')
    let result: Wallet
    read.onsuccess = () => {
      try {
        const current: Wallet = read.result ?? openWallet()
        if (action && revision !== current.revision) throw Error('Wallet changed in another tab. Review before continuing.')
        result = action ? transition(current, action) : current
        if (action || !read.result) store.put(result, 'wallet')
      } catch (error) {
        tx.abort()
        reject(error)
      }
    }
    tx.oncomplete = () => resolve(result)
    tx.onabort = () => reject(Error('The wallet could not save this change. Check browser storage.'))
  })
}
