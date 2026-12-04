/**
 * @format
 */

import {AppRegistry, Image} from 'react-native';
import App from './App';
import {name as appName} from './app.json';

import { PluginManager } from 'sn-plugin-lib';

AppRegistry.registerComponent(appName, () => App);

async function initializePlugin() {
  await PluginManager.init();
  await PluginManager.registerButton(1, ['NOTE'], {
  id: 701,
  name: 'Inkhop',
  icon: Image.resolveAssetSource(
    require('./assets/icon.png'),
  ).uri,
  showType: 1,
  });
  await PluginManager.registerConfigButton();
}

initializePlugin().catch(error => {
  console.error('Inkhop initialization failed', error);
});
