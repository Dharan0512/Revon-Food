/** The deployable functions of the add-on. index.ts exports these and nothing else. */
export {
  getRestaurantMenu,
  saveMenuItem,
  uploadMenuItemImage,
  archiveMenuItem,
  adjustMenuStock,
  setMenuItemsAvailability,
  setMenuItemsCategory,
  getStockHistory,
  restoreStockOnOrderEnd,
  refreshMenuAvailability,
} from "./menuInventory";
