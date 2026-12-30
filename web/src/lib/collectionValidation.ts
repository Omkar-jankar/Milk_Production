import type {
  AppSettingsPayload,
  CollectionSession,
  Customer,
  MilkCollection,
  SyncedItem,
} from '../types';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';

export interface CollectionValidationInput {
  customer: SyncedItem<Customer> | null;
  collectionDate: string;
  todayDate: string;
  session: CollectionSession;
  milkType: 'COW' | 'BUFFALO';
  liters: number;
  fat: number;
  snf: number;
  appSettings: AppSettingsPayload | null;
  existingCollections: ReadonlyArray<SyncedItem<MilkCollection>>;
  allCustomers?: ReadonlyArray<SyncedItem<Customer>>;
  editingSyncUuid?: string | null;
  hasResolvedRate: boolean;
}

export type CollectionValidationCode =
  | 'CUSTOMER_REQUIRED'
  | 'INVALID_QUANTITY'
  | 'INVALID_FAT'
  | 'INVALID_SNF'
  | 'FUTURE_DATE_DISALLOWED'
  | 'FAT_BELOW_MIN'
  | 'FAT_ABOVE_MAX'
  | 'SNF_BELOW_MIN'
  | 'SNF_ABOVE_MAX'
  | 'DUPLICATE_ENTRY'
  | 'RATE_UNAVAILABLE';

export interface CollectionValidationResult {
  valid: boolean;
  code?: CollectionValidationCode;
  message?: string;
}

// Strict customer identity matching is delegated to matchesCustomerIdentity (customerPortalPolicy.ts).

/**
 * Pure Milk Collection validator strictly respecting configured APP_SETTINGS
 * without inventing arbitrary quantity, FAT, or SNF limits.
 */
export function validateMilkCollectionInput(
  input: CollectionValidationInput
): CollectionValidationResult {
  if (!input.customer || input.customer.meta.deleted || input.customer.data.isDeleted) {
    return { valid: false, code: 'CUSTOMER_REQUIRED', message: 'Select an active producer first.' };
  }

  if (!Number.isFinite(input.liters) || input.liters <= 0) {
    return { valid: false, code: 'INVALID_QUANTITY', message: 'Enter a valid milk quantity greater than zero.' };
  }
  if (!Number.isFinite(input.fat) || input.fat <= 0) {
    return { valid: false, code: 'INVALID_FAT', message: 'Enter a valid FAT percentage greater than zero.' };
  }
  if (!Number.isFinite(input.snf) || input.snf <= 0) {
    return { valid: false, code: 'INVALID_SNF', message: 'Enter a valid SNF percentage greater than zero.' };
  }

  const settings = input.appSettings;
  if (settings) {
    if (settings.allowFutureCollectionDate === false && input.collectionDate > input.todayDate) {
      return {
        valid: false,
        code: 'FUTURE_DATE_DISALLOWED',
        message: `Future collection date (${input.collectionDate}) is disabled in App Settings.`,
      };
    }
    if (Number.isFinite(settings.minFatLimit) && input.fat < settings.minFatLimit) {
      return {
        valid: false,
        code: 'FAT_BELOW_MIN',
        message: `FAT ${input.fat}% is below configured minimum (${settings.minFatLimit}%).`,
      };
    }
    if (Number.isFinite(settings.maxFatLimit) && input.fat > settings.maxFatLimit) {
      return {
        valid: false,
        code: 'FAT_ABOVE_MAX',
        message: `FAT ${input.fat}% exceeds configured maximum (${settings.maxFatLimit}%).`,
      };
    }
    if (Number.isFinite(settings.minSnfLimit) && input.snf < settings.minSnfLimit) {
      return {
        valid: false,
        code: 'SNF_BELOW_MIN',
        message: `SNF ${input.snf}% is below configured minimum (${settings.minSnfLimit}%).`,
      };
    }
    if (Number.isFinite(settings.maxSnfLimit) && input.snf > settings.maxSnfLimit) {
      return {
        valid: false,
        code: 'SNF_ABOVE_MAX',
        message: `SNF ${input.snf}% exceeds configured maximum (${settings.maxSnfLimit}%).`,
      };
    }
  }

  const duplicate = input.existingCollections.find((item) => {
    if (item.meta.deleted || item.data.isDeleted || item.data.isReversed) return false;
    if (input.editingSyncUuid && item.meta.syncUuid === input.editingSyncUuid) return false;
    return (
      matchesCustomerIdentity(item.data.customerSyncUuid, item.data.customerId, input.customer!, input.allCustomers) &&
      item.data.collectionDate === input.collectionDate &&
      item.data.session === input.session &&
      item.data.milkType === input.milkType
    );
  });
  if (duplicate) {
    return {
      valid: false,
      code: 'DUPLICATE_ENTRY',
      message: `Duplicate active ${input.milkType} entry already exists for ${input.customer.data.customerCode} on ${input.collectionDate} (${input.session}).`,
    };
  }

  if (!input.hasResolvedRate) {
    return {
      valid: false,
      code: 'RATE_UNAVAILABLE',
      message: 'No active rate chart matches this date, milk type, FAT, and SNF.',
    };
  }

  return { valid: true };
}
