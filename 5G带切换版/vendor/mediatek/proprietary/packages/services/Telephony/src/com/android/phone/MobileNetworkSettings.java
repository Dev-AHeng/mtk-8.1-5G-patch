/*
 * Copyright (C) 2006 The Android Open Source Project
 * 
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.phone;

import android.app.ActionBar;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnKeyListener;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.AsyncResult;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.UserManager;
import android.preference.ListPreference;
import android.preference.Preference;
//M: Use prefactivity
import android.preference.PreferenceActivity;
//import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.CarrierConfigManager;
import android.telephony.PhoneStateListener;
import android.telephony.RadioAccessFamily;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.widget.TabHost;

import com.android.ims.ImsManager;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.TelephonyIntents;
import com.android.internal.telephony.TelephonyProperties;
import com.android.settingslib.RestrictedLockUtils;

import com.mediatek.ims.internal.MtkImsManager;
import com.mediatek.internal.telephony.IMtkTelephonyEx;
import com.mediatek.internal.telephony.MtkPhoneConstants;
import com.mediatek.internal.telephony.MtkTelephonyIntents;
import com.mediatek.internal.telephony.RadioCapabilitySwitchUtil;
import com.mediatek.phone.PhoneFeatureConstants.FeatureOption;
import com.mediatek.phone.ext.ExtensionManager;
import com.mediatek.settings.Enhanced4GLteSwitchPreference;
import com.mediatek.settings.MobileNetworkSettingsOmEx;
import com.mediatek.settings.TelephonyUtils;
import com.mediatek.settings.cdma.CdmaNetworkSettings;
import com.mediatek.settings.cdma.TelephonyUtilsEx;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import mediatek.telephony.MtkCarrierConfigManager;
import android.content.ComponentName;
/**
 * "Mobile network settings" screen.  This screen lets you
 * enable/disable mobile data, and control data roaming and other
 * network-specific mobile data features.  It's used on non-voice-capable
 * tablets as well as regular phone devices.
 *
 * Note that this Activity is part of the phone app, even though
 * you reach it from the "Wireless & Networks" section of the main
 * Settings app.  It's not part of the "Call settings" hierarchy that's
 * available from the Phone app (see CallFeaturesSetting for that.)
 */
public class MobileNetworkSettings extends PreferenceActivity implements
        DialogInterface.OnClickListener, DialogInterface.OnDismissListener,
        Preference.OnPreferenceChangeListener {
    private enum TabState {
        NO_TABS, UPDATE, DO_NOTHING
    }


    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        final int itemId = item.getItemId();
        switch (itemId) {
            // Respond to the action bar's Up/Home button
            case android.R.id.home:
                finish();
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

        // debug data
        private static final String LOG_TAG = "NetworkSettings";
        private static final boolean DBG = "eng".equals(Build.TYPE);
        public static final int REQUEST_CODE_EXIT_ECM = 17;

        // Number of active Subscriptions to show tabs
        private static final int TAB_THRESHOLD = 2;

        // fragment tag for roaming data dialog
        private static final String ROAMING_TAG = "RoamingDialogFragment";

        //String keys for preference lookup
        public static final String BUTTON_PREFERED_NETWORK_MODE = "preferred_network_mode_key";
        private static final String BUTTON_ROAMING_KEY = "button_roaming_key";
        private static final String BUTTON_CDMA_LTE_DATA_SERVICE_KEY = "cdma_lte_data_service_key";
        public static final String BUTTON_ENABLED_NETWORKS_KEY = "enabled_networks_key";
        private static final String BUTTON_4G_LTE_KEY = "enhanced_4g_lte";
        private static final String BUTTON_CELL_BROADCAST_SETTINGS = "cell_broadcast_settings";
        private static final String BUTTON_APN_EXPAND_KEY = "button_apn_key";
        private static final String BUTTON_OPERATOR_SELECTION_EXPAND_KEY = "button_carrier_sel_key";
        private static final String BUTTON_CARRIER_SETTINGS_KEY = "carrier_settings_key";
        private static final String BUTTON_CDMA_SYSTEM_SELECT_KEY = "cdma_system_select_key";
        private static final String ENHANCED_4G_MODE_ENABLED_SIM2 = "volte_vt_enabled_sim2";

        //private final BroadcastReceiver mPhoneChangeReceiver = new PhoneChangeReceiver();

        static int preferredNetworkMode = Phone.PREFERRED_NT_MODE;

        //Information about logical "up" Activity
        private static final String UP_ACTIVITY_PACKAGE = "com.android.settings";
        private static final String UP_ACTIVITY_CLASS =
                "com.android.settings.Settings$WirelessSettingsActivity";

        private SubscriptionManager mSubscriptionManager;
        private TelephonyManager mTelephonyManager;

        //UI objects
        private ListPreference mButtonPreferredNetworkMode;
        private ListPreference mButtonEnabledNetworks;
        private RestrictedSwitchPreference mButtonDataRoam;
        private SwitchPreference mButton4glte;
        private Preference mLteDataServicePref;

        private static final String iface = "rmnet0"; //TODO: this will go away
        private List<SubscriptionInfo> mActiveSubInfos;

        private UserManager mUm;
        private Phone mPhone;
        private MyHandler mHandler;
        private boolean mOkClicked;

        // We assume the the value returned by mTabHost.getCurrentTab() == slotId
        private TabHost mTabHost;

        //GsmUmts options and Cdma options
        GsmUmtsOptions mGsmUmtsOptions;
        CdmaOptions mCdmaOptions;

        private Preference mClickedPreference;
        private boolean mShow4GForLTE;
        private boolean mIsGlobalCdma;
        private boolean mUnavailable;
        /// Add for C2K OM features
        private CdmaNetworkSettings mCdmaNetworkSettings;
				
        public String signaltype = SystemProperties.get("persist.sys.signaltype", "4").trim();//
		
        public static final int ADD_5G = 9999;//
				

        private final PhoneStateListener mPhoneStateListener = new PhoneStateListener() {
            /*
             * Enable/disable the 'Enhanced 4G LTE Mode' when in/out of a call
             * and depending on TTY mode and TTY support over VoLTE.
             * @see android.telephony.PhoneStateListener#onCallStateChanged(int,
             * java.lang.String)
             */
            @Override
            public void onCallStateChanged(int state, String incomingNumber) {
                if (DBG) log("PhoneStateListener.onCallStateChanged: state=" + state);
                updateScreenStatus();

                /// M: should also update enable state in other places, so exact to method
                updateEnhanced4glteEnableState();
                /*boolean enabled = (state == TelephonyManager.CALL_STATE_IDLE) &&
                        MtkImsManager.isNonTtyOrTtyOnVolteEnabled(getApplicationContext(),
                                mPhone.getPhoneId());
                Preference pref = getPreferenceScreen().findPreference(BUTTON_4G_LTE_KEY);
                if (pref != null) pref.setEnabled(enabled && hasActiveSubscriptions());*/

            }
            /**
             *  For CU volte feature.
             */
            @Override
            public void onServiceStateChanged(ServiceState state) {
                if (ExtensionManager.getMobileNetworkSettingsExt().customizeCUVolte()) {
                    updateEnhanced4glteEnableState();
                }
            }
        };

    /** This is a method implemented for DialogInterface.OnClickListener.
     * Used to dismiss the dialogs when they come up.
     * @param dialog roaming dialog
     * @param which button response.
     */
    public void onClick(DialogInterface dialog, int which) {
        if (which == DialogInterface.BUTTON_POSITIVE) {
            mPhone.setDataRoamingEnabled(true);
            mOkClicked = true;
        } else {
            // Reset the toggle
            mButtonDataRoam.setChecked(false);
        }
    }

    @Override
    public void onDismiss(DialogInterface dialog) {
        // Assuming that onClick gets called first
        mButtonDataRoam.setChecked(mOkClicked);
    }

        /**
         * Invoked on each preference click in this hierarchy, overrides
         * PreferenceActivity's implementation.  Used to make sure we track the
         * preference click events.
         */
        @Override
        public boolean onPreferenceTreeClick(PreferenceScreen preferenceScreen,
                                             Preference preference) {
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            /** TODO: Refactor and get rid of the if's using subclasses */
            final int phoneSubId = mPhone.getSubId();
            if (mCdmaNetworkSettings != null &&
                mCdmaNetworkSettings.onPreferenceTreeClick(preferenceScreen, preference)) {
                return true;
            }
          /// M: Add for Plug-in @{
            if (ExtensionManager.getMobileNetworkSettingsExt()
                    .onPreferenceTreeClick(preferenceScreen, preference)) {
                return true;
            }
            /// @}
            if (preference.getKey().equals(BUTTON_4G_LTE_KEY)) {
                return true;
            } else if (mGsmUmtsOptions != null &&
                    mGsmUmtsOptions.preferenceTreeClick(preference) == true) {
                return true;
            } else if (mCdmaOptions != null &&
                    mCdmaOptions.preferenceTreeClick(preference) == true) {
                /** M: Change get ECM mode by function @{
                if (Boolean.parseBoolean(
                        SystemProperties.get(TelephonyProperties.PROPERTY_INECM_MODE))) {
                */
                if (mPhone.isInEcm()) {
                /** @} */

                    mClickedPreference = preference;

                    // In ECM mode launch ECM app dialog
                    startActivityForResult(
                            new Intent(TelephonyIntents.ACTION_SHOW_NOTICE_ECM_BLOCK_OTHERS, null),
                            REQUEST_CODE_EXIT_ECM);
                }
                return true;
            } else if (preference == mButtonPreferredNetworkMode) {
                //displays the value taken from the Settings.System
                int settingsNetworkMode = android.provider.Settings.Global.getInt(
                        mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                        preferredNetworkMode);
                mButtonPreferredNetworkMode.setValue(Integer.toString(settingsNetworkMode));
                return true;
            } else if (preference == mLteDataServicePref) {
                String tmpl = android.provider.Settings.Global.getString(
                        getContentResolver(),
                        android.provider.Settings.Global.SETUP_PREPAID_DATA_SERVICE_URL);
                if (!TextUtils.isEmpty(tmpl)) {
                    TelephonyManager tm = (TelephonyManager) getSystemService(
                            Context.TELEPHONY_SERVICE);
                    String imsi = tm.getSubscriberId();
                    if (imsi == null) {
                        imsi = "";
                    }
                    final String url = TextUtils.isEmpty(tmpl) ? null
                            : TextUtils.expandTemplate(tmpl, imsi).toString();
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(intent);
                } else {
                    android.util.Log.e(LOG_TAG, "Missing SETUP_PREPAID_DATA_SERVICE_URL");
                }
                return true;
            }  else if (preference == mButtonEnabledNetworks) {//
                int settingsNetworkMode = android.provider.Settings.Global.getInt(
                        mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                        preferredNetworkMode);
                Log.d(LOG_TAG, "onPreferenceTreeClick settingsNetworkMode: " + settingsNetworkMode);
                /** M: Remove this for LW project, for we need set a temple value.
                mButtonEnabledNetworks.setValue(Integer.toString(settingsNetworkMode));
                */
                return true;
            } else if (preference == mButtonDataRoam) {
                // Do not disable the preference screen if the user clicks Data roaming.
                return true;
            } else {
                // if the button is anything but the simple toggle preference,
                // we'll need to disable all preferences to reject all click
                // events until the sub-activity's UI comes up.
                preferenceScreen.setEnabled(false);
                // Let the intents be launched by the Preference manager
                return false;
            }
        }

        private final SubscriptionManager.OnSubscriptionsChangedListener
                mOnSubscriptionsChangeListener
                = new SubscriptionManager.OnSubscriptionsChangedListener() {
            @Override
            public void onSubscriptionsChanged() {
                if (DBG) {
                    log("onSubscriptionsChanged:");
                }
                /// M: add for hot swap @{
                if (TelephonyUtils.isHotSwapHanppened(
                            mActiveSubInfos, PhoneUtils.getActiveSubInfoList())) {
                    if (DBG) {
                        log("onSubscriptionsChanged:hot swap hanppened");
                    }
                    dissmissDialog(mButtonPreferredNetworkMode);
                    dissmissDialog(mButtonEnabledNetworks);
                    finish();
                    return;
                }
                /// @}
                initializeSubscriptions();
            }
        };

        private void initializeSubscriptions() {
            if (isDestroyed()) {
                // Process preferences in activity only if its not destroyed
                return;
            }
            int currentTab = 0;
            if (DBG) log("initializeSubscriptions:+");

            // Before updating the the active subscription list check
            // if tab updating is needed as the list is changing.
            List<SubscriptionInfo> sil = mSubscriptionManager.getActiveSubscriptionInfoList();
            TabState state = isUpdateTabsNeeded(sil);

            // Update to the active subscription list
            mActiveSubInfos.clear();
            if (sil != null) {
                mActiveSubInfos.addAll(sil);
                /* M: remove for 3SIM feature
                // If there is only 1 sim then currenTab should represent slot no. of the sim.
                if (sil.size() == 1) {
                    currentTab = sil.get(0).getSimSlotIndex();
                }*/
            }

            switch (state) {
                case UPDATE: {
                    if (DBG) {
                        log("initializeSubscriptions: UPDATE");
                    }
                    currentTab = mTabHost != null ? mTabHost.getCurrentTab() : mCurrentTab;

                    setContentView(com.android.internal.R.layout.common_tab_settings);

                    mTabHost = (TabHost) findViewById(android.R.id.tabhost);
                    mTabHost.setup();

                    // Update the tabName. Since the mActiveSubInfos are in slot order
                    // we can iterate though the tabs and subscription info in one loop. But
                    // we need to handle the case where a slot may be empty.

                    /// M: change design for 3SIM feature @{
                    for (int index = 0; index  < mActiveSubInfos.size(); index++) {
                        String tabName = String.valueOf(mActiveSubInfos.get(index).
                                getDisplayName());
                        if (DBG) {
                            log("initializeSubscriptions: tab=" + index + " name=" + tabName);
                        }

                        mTabHost.addTab(buildTabSpec(String.valueOf(index), tabName));
                    }
                    /// @}

                    mTabHost.setOnTabChangedListener(mTabListener);
                    mTabHost.setCurrentTab(currentTab);
                    break;
                }
                case NO_TABS: {
                    if (DBG) log("initializeSubscriptions: NO_TABS");

                    if (mTabHost != null) {
                        mTabHost.clearAllTabs();
                        mTabHost = null;
                    }
                    setContentView(com.android.internal.R.layout.common_tab_settings);
                    break;
                }
                case DO_NOTHING: {
                    if (DBG) log("initializeSubscriptions: DO_NOTHING");
                    if (mTabHost != null) {
                        currentTab = mTabHost.getCurrentTab();
                    }
                    break;
                }
            }
            updatePhone(convertTabToSlot(currentTab));
						//android.util.Log.d("ChenMin0112", " 441 Start Call updateBody");
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            updateBody();
            if (DBG) log("initializeSubscriptions:-");
        }

        private TabState isUpdateTabsNeeded(List<SubscriptionInfo> newSil) {
            TabState state = TabState.DO_NOTHING;
            if (newSil == null) {
                if (mActiveSubInfos.size() >= TAB_THRESHOLD) {
                    if (DBG) log("isUpdateTabsNeeded: NO_TABS, size unknown and was tabbed");
                    state = TabState.NO_TABS;
                }
            } else if (newSil.size() < TAB_THRESHOLD && mActiveSubInfos.size() >= TAB_THRESHOLD) {
                if (DBG) log("isUpdateTabsNeeded: NO_TABS, size went to small");
                state = TabState.NO_TABS;
            } else if (newSil.size() >= TAB_THRESHOLD && mActiveSubInfos.size() < TAB_THRESHOLD) {
                if (DBG) log("isUpdateTabsNeeded: UPDATE, size changed");
                state = TabState.UPDATE;
            } else if (newSil.size() >= TAB_THRESHOLD) {
                Iterator<SubscriptionInfo> siIterator = mActiveSubInfos.iterator();
                for (SubscriptionInfo newSi : newSil) {
                    SubscriptionInfo curSi = siIterator.next();
                    if (!newSi.getDisplayName().equals(curSi.getDisplayName())) {
                        if (DBG) log("isUpdateTabsNeeded: UPDATE, new name="
                                + newSi.getDisplayName());
                        state = TabState.UPDATE;
                        break;
                    }
                }
            }
            if (DBG) {
                Log.i(LOG_TAG, "isUpdateTabsNeeded:- " + state
                        + " newSil.size()=" + ((newSil != null) ? newSil.size() : 0)
                        + " mActiveSubInfos.size()=" + mActiveSubInfos.size());
            }
            return state;
        }

        private TabHost.OnTabChangeListener mTabListener = new TabHost.OnTabChangeListener() {
            @Override
            public void onTabChanged(String tabId) {
                if (DBG) log("onTabChanged:");
                // The User has changed tab; update the body.
                updatePhone(convertTabToSlot(Integer.parseInt(tabId)));
                mCurrentTab = Integer.parseInt(tabId);
								//android.util.Log.d("ChenMin0112", " 486 Start Call updateBody");
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                updateBody();
            }
        };

        private void updatePhone(int slotId) {
            final SubscriptionInfo sir = mSubscriptionManager
                    .getActiveSubscriptionInfoForSimSlotIndex(slotId);
            if (sir != null) {
                mPhone = PhoneFactory.getPhone(
                        SubscriptionManager.getPhoneId(sir.getSubscriptionId()));
            }
            if (mPhone == null) {
                // Do the best we can
                mPhone = PhoneGlobals.getPhone();
            }
            Log.i(LOG_TAG, "updatePhone:- slotId=" + slotId + " sir=" + sir);
        }

        private TabHost.TabContentFactory mEmptyTabContent = new TabHost.TabContentFactory() {
            @Override
            public View createTabContent(String tag) {
                return new View(mTabHost.getContext());
            }
        };

        private TabHost.TabSpec buildTabSpec(String tag, String title) {
            return mTabHost.newTabSpec(tag).setIndicator(title).setContent(
                    mEmptyTabContent);
        }

        @Override
        public void onCreate(Bundle icicle) {
            Log.i(LOG_TAG, "onCreate:+");
             /// Add for cmcc open market @{
             mOmEx = new MobileNetworkSettingsOmEx(this);
            /// @}
            super.onCreate(icicle);
						
            preferredNetworkMode = SystemProperties.get("persist.sys.signaltype").trim().equals("3") ? 0 : 9;
						
            mHandler = new MyHandler();
            mUm = (UserManager) getSystemService(Context.USER_SERVICE);
            mSubscriptionManager = SubscriptionManager.from(this);
            mTelephonyManager = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            boolean isAdmin = mUm.isAdminUser();
            Log.d(LOG_TAG, "isAdmin = " + isAdmin);

            if (!isAdmin || mUm.hasUserRestriction(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS)) {
                mUnavailable = true;
                setContentView(R.layout.telephony_disallowed_preference_screen);
                return;
            }

            addPreferencesFromResource(R.xml.network_setting_fragment);

            mButton4glte = (SwitchPreference) findPreference(BUTTON_4G_LTE_KEY);
            mButton4glte.setOnPreferenceChangeListener(this);

            try {
                Context con = createPackageContext("com.android.systemui", 0);
                int id = con.getResources().getIdentifier("config_show4GForLTE",
                        "bool", "com.android.systemui");
                mShow4GForLTE = con.getResources().getBoolean(id);
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(LOG_TAG, "NameNotFoundException for show4GFotLTE");
                mShow4GForLTE = false;
            }
            Log.d(LOG_TAG, "mShow4GForLTE: " + mShow4GForLTE);

            //get UI object references
            PreferenceScreen prefSet = getPreferenceScreen();

            mButtonDataRoam = (RestrictedSwitchPreference) prefSet.findPreference(
                    BUTTON_ROAMING_KEY);
            mButtonPreferredNetworkMode = (ListPreference) prefSet.findPreference(
                    BUTTON_PREFERED_NETWORK_MODE);
            mButtonEnabledNetworks = (ListPreference) prefSet.findPreference(
                    BUTTON_ENABLED_NETWORKS_KEY);
            mButtonDataRoam.setOnPreferenceChangeListener(this);

            mLteDataServicePref = prefSet.findPreference(BUTTON_CDMA_LTE_DATA_SERVICE_KEY);

            // Initialize mActiveSubInfo
            int max = mSubscriptionManager.getActiveSubscriptionInfoCountMax();
            mActiveSubInfos = new ArrayList<SubscriptionInfo>(max);

            initIntentFilter();
            try {
                registerReceiver(mReceiver, mIntentFilter);
            } catch (Exception e) {
                Log.e(LOG_TAG, "Receiver Already registred");
            }

            mSubscriptionManager.addOnSubscriptionsChangedListener(mOnSubscriptionsChangeListener);
            mTelephonyManager.listen(
                    mPhoneStateListener,
                    PhoneStateListener.LISTEN_CALL_STATE
                    | PhoneStateListener.LISTEN_SERVICE_STATE
                    );

            /// M: for screen rotate
            if (icicle != null) {
                mCurrentTab = icicle.getInt(CURRENT_TAB);
            }
            initializeSubscriptions();

            /// M: [CT VOLTE]
            getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(Settings.Global.ENHANCED_4G_MODE_ENABLED),
                    true, mContentObserver);
            getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(ENHANCED_4G_MODE_ENABLED_SIM2),
                    true, mContentObserver);
            Log.i(LOG_TAG, "onCreate:-");
        }

        /// M: Replaced with mReceiver
        /*private class PhoneChangeReceiver extends BroadcastReceiver {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.i(LOG_TAG, "onReceive:");
                // When the radio changes (ex: CDMA->GSM), refresh all options.
                mGsmUmtsOptions = null;
                mCdmaOptions = null;
                updateBody();
            }
        }*/

        @Override
        public void onDestroy() {
            super.onDestroy();

            boolean isAdmin = mUm.isAdminUser();
            Log.d(LOG_TAG, "onDestroy, isAdmin = " + isAdmin);
            if (!isAdmin) {
                return;
            }

            try {
                unregisterReceiver(mReceiver);
            } catch (Exception e) {
                Log.e(LOG_TAG, "Receiver Already unregistred");
            }
            ExtensionManager.getMobileNetworkSettingsExt().unRegister();
            log("onDestroy ");
            if (mCdmaNetworkSettings != null) {
                mCdmaNetworkSettings.onDestroy();
                mCdmaNetworkSettings = null;
            }
            if (mSubscriptionManager != null) {
                mSubscriptionManager
                        .removeOnSubscriptionsChangedListener(mOnSubscriptionsChangeListener);
            }
            if (mTelephonyManager != null) {
                mTelephonyManager.listen(mPhoneStateListener, PhoneStateListener.LISTEN_NONE);
            }
            /// M: [CT VOLTE] @{
            getContentResolver().unregisterContentObserver(mContentObserver);
            /// M: [CT VOLTE] @{
            if (TelephonyUtilsEx.isCtVolteEnabled()
                    && TelephonyUtilsEx.isCt4gSim(mPhone.getSubId())) {
                getContentResolver().unregisterContentObserver(mNetworkObserver);
            }
            if (mDialog != null && mDialog.isShowing()) {
                mDialog.dismiss();
            }
            /// @}
            /// Add for cmcc open market @{
            if (mOmEx != null) {
                mOmEx.unRegister();
            }
            /// @}
        }

        @Override
        public void onResume() {
            super.onResume();
            Log.i(LOG_TAG, "onResume:+");

            if (mUnavailable) {
                Log.i(LOG_TAG, "onResume:- ignore mUnavailable == false");
                return;
            }

            /// M: for C2K OM features @{
            if (mCdmaNetworkSettings != null) {
                mCdmaNetworkSettings.onResume();
            }
            /// @}
            // upon resumption from the sub-activity, make sure we re-enable the
            // preferences.
            //getPreferenceScreen().setEnabled(true);

            // Set UI state in onResume because a user could go home, launch some
            // app to change this setting's backend, and re-launch this settings app
            // and the UI state would be inconsistent with actual state
            mButtonDataRoam.setChecked(mPhone.getDataRoamingEnabled());

            if (getPreferenceScreen().findPreference(BUTTON_PREFERED_NETWORK_MODE) != null
                    || getPreferenceScreen().findPreference(BUTTON_ENABLED_NETWORKS_KEY) != null)  {
                updatePreferredNetworkUIFromDb();
            }
            /*ImsManager imsManager = ImsManager.getInstance(getApplicationContext(),
                    mPhone.getPhoneId());
            if (imsManager.isVolteEnabledByPlatformForSlot()
                    && ImsManager.isVolteProvisionedOnDevice(this)) {
                TelephonyManager tm =
                        (TelephonyManager) getSystemService(
                                Context.TELEPHONY_SERVICE);
                tm.listen(mPhoneStateListener, PhoneStateListener.LISTEN_CALL_STATE);
            }

            // NOTE: Buttons will be enabled/disabled in mPhoneStateListener
            boolean enh4glteMode = MtkImsManager.isEnhanced4gLteModeSettingEnabledByUser(this,
                    mPhone.getPhoneId()) && MtkImsManager.isNonTtyOrTtyOnVolteEnabled(this,
                    mPhone.getPhoneId());
            mButton4glte.setChecked(enh4glteMode);*/

            mSubscriptionManager.addOnSubscriptionsChangedListener(mOnSubscriptionsChangeListener);

            /// M: For screen update
            updateScreenStatus();

            /// M: For plugin to update UI
            ExtensionManager.getMobileNetworkSettingsExt().onResume();

            Log.i(LOG_TAG, "onResume:-");

        }

        private boolean hasActiveSubscriptions() {
            return mActiveSubInfos.size() > 0;
        }

        private void updateBody() {
            Context context = getApplicationContext();
            PreferenceScreen prefSet = getPreferenceScreen();
            boolean isLteOnCdma = mPhone.getLteOnCdmaMode() == PhoneConstants.LTE_ON_CDMA_TRUE;
            final int phoneSubId = mPhone.getSubId();

            if (DBG) {
                log("updateBody: isLteOnCdma=" + isLteOnCdma + " phoneSubId=" + phoneSubId);
            }

            if (prefSet != null) {
                prefSet.removeAll();
                prefSet.addPreference(mButtonDataRoam);
                prefSet.addPreference(mButtonPreferredNetworkMode);
                prefSet.addPreference(mButtonEnabledNetworks);
                prefSet.addPreference(mButton4glte);
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
			//prefSet.removePreference(mButtonEnabledNetworks);//=========================
            int settingsNetworkMode = android.provider.Settings.Global.getInt(
                    mPhone.getContext().getContentResolver(),
                    android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                    preferredNetworkMode);

            PersistableBundle carrierConfig =
                    PhoneGlobals.getInstance().getCarrierConfigForSubId(mPhone.getSubId());
            mIsGlobalCdma = isLteOnCdma
                    && carrierConfig.getBoolean(CarrierConfigManager.KEY_SHOW_CDMA_CHOICES_BOOL);
            if (carrierConfig.getBoolean(
                    CarrierConfigManager.KEY_HIDE_CARRIER_NETWORK_SETTINGS_BOOL)) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                prefSet.removePreference(mButtonPreferredNetworkMode);
                prefSet.removePreference(mButtonEnabledNetworks);
                prefSet.removePreference(mLteDataServicePref);
            } else if (carrierConfig.getBoolean(CarrierConfigManager
                    .KEY_HIDE_PREFERRED_NETWORK_TYPE_BOOL)
                    && !mPhone.getServiceState().getRoaming()) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                prefSet.removePreference(mButtonPreferredNetworkMode);
                prefSet.removePreference(mButtonEnabledNetworks);

                final int phoneType = mPhone.getPhoneType();
                if (phoneType == PhoneConstants.PHONE_TYPE_CDMA) {
                    mCdmaOptions = new CdmaOptions(this, prefSet, mPhone);
                    // In World mode force a refresh of GSM Options.
                    if (isWorldMode()) {
                        mGsmUmtsOptions = null;
                    }
                } else if (phoneType == PhoneConstants.PHONE_TYPE_GSM) {
                    mGsmUmtsOptions = new GsmUmtsOptions(this, prefSet, phoneSubId);
                } else {
                    throw new IllegalStateException("Unexpected phone type: " + phoneType);
                }
                // Since pref is being hidden from user, set network mode to default
                // in case it is currently something else. That is possible if user
                // changed the setting while roaming and is now back to home network.
								//android.util.Log.d("ChenMin0112", " updateBody 692 preferredNetworkMode = " + preferredNetworkMode);
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + " preferredNetworkMode = " + preferredNetworkMode);
                settingsNetworkMode = preferredNetworkMode;
            } else if (carrierConfig.getBoolean(
                    CarrierConfigManager.KEY_WORLD_PHONE_BOOL) == true) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                prefSet.removePreference(mButtonEnabledNetworks);
                // set the listener for the mButtonPreferredNetworkMode list
                // preference so we can issue
                // change Preferred Network Mode.
                mButtonPreferredNetworkMode.setOnPreferenceChangeListener(this);

                mCdmaOptions = new CdmaOptions(this, prefSet, mPhone);
                mGsmUmtsOptions = new GsmUmtsOptions(this, prefSet, phoneSubId);
            } else {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                prefSet.removePreference(mButtonPreferredNetworkMode);
                final int phoneType = mPhone.getPhoneType();
                int mainPhoneId = SubscriptionManager.INVALID_PHONE_INDEX;
                IMtkTelephonyEx iTelEx = IMtkTelephonyEx.Stub.asInterface(
                                                        ServiceManager.getService("phoneEx"));
                if (iTelEx != null) {
                    try {
                        mainPhoneId = iTelEx.getMainCapabilityPhoneId();
                    } catch (RemoteException e) {
                        log("getMainCapabilityPhoneId: remote exception");
                    }
                } else {
                    log("IMtkTelephonyEx service not ready!");
                    mainPhoneId = RadioCapabilitySwitchUtil.getMainCapabilityPhoneId();
                }
                if (TelephonyUtilsEx.isCDMAPhone(mPhone)
                    /// M: [CT VOLTE]
                    || (TelephonyUtilsEx.isCtVolteEnabled() &&
                        TelephonyUtilsEx.isCt4gSim(mPhone.getSubId()) &&
                        !TelephonyUtilsEx.isRoaming(mPhone) &&
                        (!TelephonyUtilsEx.isBothslotCtSim(mSubscriptionManager) ||
                        (mainPhoneId == mPhone.getPhoneId())))) {
                    log("phoneType == PhoneConstants.PHONE_TYPE_CDMA or is CT VOLTE...");
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    int lteForced = android.provider.Settings.Global.getInt(
                            mPhone.getContext().getContentResolver(),
                            android.provider.Settings.Global.LTE_SERVICE_FORCED + mPhone.getSubId(),
                            0);

                    if (isLteOnCdma) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        if (lteForced == 0) {
                            mButtonEnabledNetworks.setEntries(
                                    R.array.enabled_networks_cdma_choices);
                            mButtonEnabledNetworks.setEntryValues(
                                    R.array.enabled_networks_cdma_values);
                        } else {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", settingsNetworkMode = " + settingsNetworkMode);
                            switch (settingsNetworkMode) {
                                case Phone.NT_MODE_CDMA:
                                case Phone.NT_MODE_CDMA_NO_EVDO:
                                case Phone.NT_MODE_EVDO_NO_CDMA:
                                    mButtonEnabledNetworks.setEntries(
                                            R.array.enabled_networks_cdma_no_lte_choices);
                                    mButtonEnabledNetworks.setEntryValues(
                                            R.array.enabled_networks_cdma_no_lte_values);
                                    break;
                                case Phone.NT_MODE_GLOBAL:
                                case Phone.NT_MODE_LTE_CDMA_AND_EVDO:
                                case Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA:
                                case Phone.NT_MODE_LTE_ONLY:
                                    mButtonEnabledNetworks.setEntries(
                                            R.array.enabled_networks_cdma_only_lte_choices);
                                    mButtonEnabledNetworks.setEntryValues(
                                            R.array.enabled_networks_cdma_only_lte_values);
                                    break;
                                default:
                                    mButtonEnabledNetworks.setEntries(
                                            R.array.enabled_networks_cdma_choices);
                                    mButtonEnabledNetworks.setEntryValues(
                                            R.array.enabled_networks_cdma_values);
                                    break;
                            }
                        }
                    }
                    mCdmaOptions = new CdmaOptions(this, prefSet, mPhone);

                    // In World mode force a refresh of GSM Options.
                    if (isWorldMode()) {
                        mGsmUmtsOptions = null;
                    }
                } else if (phoneType == PhoneConstants.PHONE_TYPE_GSM) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", phoneType == PhoneConstants.PHONE_TYPE_GSM");
                    if (isSupportTdscdma()) {
                        mButtonEnabledNetworks.setEntries(
                                R.array.enabled_networks_tdscdma_choices);
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_tdscdma_values);
                    } else if (!carrierConfig.getBoolean(CarrierConfigManager.KEY_PREFER_2G_BOOL)
                            && !getResources().getBoolean(R.bool.config_enabled_lte)) {
                        mButtonEnabledNetworks.setEntries(
                                R.array.enabled_networks_except_gsm_lte_choices);
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_except_gsm_lte_values);
                    } else if (!carrierConfig.getBoolean(CarrierConfigManager.KEY_PREFER_2G_BOOL)) {
                        int select = (mShow4GForLTE == true) ?
                                R.array.enabled_networks_except_gsm_4g_choices
                                : R.array.enabled_networks_except_gsm_choices;
                        mButtonEnabledNetworks.setEntries(select);
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_except_gsm_values);
                    } else if (!FeatureOption.isMtkLteSupport()) {
                        mButtonEnabledNetworks.setEntries(
                                R.array.enabled_networks_except_lte_choices);
                        if (isC2kLteSupport() && FeatureOption.isNeedDisable4G()) {
                            log("for bad phone change entries~");
                            mButtonEnabledNetworks.setEntryValues(
                                    R.array.enabled_networks_except_lte_values_c2k);
                        } else {
                            mButtonEnabledNetworks.setEntryValues(
                                    R.array.enabled_networks_except_lte_values);
                        }
                    } else if (mIsGlobalCdma) {
                        mButtonEnabledNetworks.setEntries(
                                R.array.enabled_networks_cdma_choices);
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_cdma_values);
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + " else");
                        /// Add for RJIL Subsidy lock Settings @{
                        String ratProtocol2 = SystemProperties.get("persist.radio.mtk_ps2_rat");
                        if (SystemProperties.get("ro.mtk_subsidy_lock_support", "0").equals("1") &&
                            !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            if (TelephonyUtils.isSimTypeJio(getApplicationContext(),
                                    mPhone.getSubId())) {
                                mButtonEnabledNetworks.setEntries(
                                        R.array.preferred_network_mode_choices_lte_only);
                                mButtonEnabledNetworks.setEntryValues(
                                        R.array.preferred_network_mode_values_lte_only);
                            } else if (ratProtocol2.equalsIgnoreCase("L/W/G")) {
                                mButtonEnabledNetworks.setEntries(
                                        R.array.preferred_network_mode_choices_multiple);
                                mButtonEnabledNetworks.setEntryValues(
                                        R.array.preferred_network_mode_values_multiple);
                            }
                        /// @}
                        } else {//here
														////android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            int select = (mShow4GForLTE == true) ?
                                    R.array.enabled_networks_4g_choices :
                                    R.array.enabled_networks_choices;
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", select = " + select + ", 4g_choices = " + R.array.enabled_networks_4g_choices + ", choices = " + R.array.enabled_networks_choices + ", 888888");
                            mButtonEnabledNetworks.setEntries(select);
                            ExtensionManager.getMobileNetworkSettingsExt().changeEntries(
                                    mButtonEnabledNetworks);
                            /// Add for C2K @{
                            if (isC2kLteSupport()) {
																//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                                if (DBG) {
                                    log("Change to C2K values");
                                }
                                mButtonEnabledNetworks.setEntryValues(
                                        R.array.enabled_networks_values_c2k);
                            } else {//here
																//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", 888888");
                                mButtonEnabledNetworks.setEntryValues(
                                        R.array.enabled_networks_values);
                            }
                            /// @}
                        }
                    }
                    mGsmUmtsOptions = new GsmUmtsOptions(this, prefSet, phoneSubId);
                } else {
                    throw new IllegalStateException("Unexpected phone type: " + phoneType);
                }
                if (isWorldMode()) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", isWorldMode()");
                    mButtonEnabledNetworks.setEntries(
                            R.array.preferred_network_mode_choices_world_mode);
                    mButtonEnabledNetworks.setEntryValues(
                            R.array.preferred_network_mode_values_world_mode);
                }
                mButtonEnabledNetworks.setOnPreferenceChangeListener(this);
                if (DBG) log("settingsNetworkMode: " + settingsNetworkMode);
            }

            final boolean missingDataServiceUrl = TextUtils.isEmpty(
                    android.provider.Settings.Global.getString(getContentResolver(),
                            android.provider.Settings.Global.SETUP_PREPAID_DATA_SERVICE_URL));
            if (!isLteOnCdma || missingDataServiceUrl) {
                prefSet.removePreference(mLteDataServicePref);
            } else {
                android.util.Log.d(LOG_TAG, "keep ltePref");
            }
            /// M: add mtk feature.
            onCreateMTK(prefSet);
            // Enable enhanced 4G LTE mode settings depending on whether exists on platform
             // Enable enhanced 4G LTE mode settings depending on whether exists on platform
            /** M: Add For [MTK_Enhanced4GLTE] @{
            ImsManager imsManager = ImsManager.getInstance(getApplicationContext(),
                    mPhone.getPhoneId());
            if (!(isVolteEnabled() &&
                    MtkImsManager.isVolteProvisionedOnDevice(this))) {
                Preference pref = prefSet.findPreference(BUTTON_4G_LTE_KEY);
                if (pref != null) {
                    prefSet.removePreference(pref);
                }
            }
            @} */
            if (carrierConfig.getBoolean(MtkCarrierConfigManager.MTK_KEY_ROAMING_BAR_GUARD_BOOL)) {
                int order = mButtonDataRoam.getOrder();
                prefSet.removePreference(mButtonDataRoam);
                Preference sprintPreference = new Preference(this);
                sprintPreference.setKey(BUTTON_SPRINT_ROAMING_SETTINGS);
                sprintPreference.setTitle(R.string.roaming_settings);
                Intent intentRoaming = new Intent();
                intentRoaming.setClassName("com.android.phone",
                        "com.mediatek.services.telephony.RoamingSettings");
                intentRoaming.putExtra(SubscriptionInfoHelper.SUB_ID_EXTRA, mPhone.getSubId());
                sprintPreference.setIntent(intentRoaming);
                sprintPreference.setOrder(order);
                prefSet.addPreference(sprintPreference);
            }
            ActionBar actionBar = getActionBar();
            if (actionBar != null) {
                // android.R.id.home will be triggered in onOptionsItemSelected()
                actionBar.setDisplayHomeAsUpEnabled(true);
            }

            // Enable link to CMAS app settings depending on the value in config.xml.
            final boolean isCellBroadcastAppLinkEnabled = getResources().getBoolean(
                    com.android.internal.R.bool.config_cellBroadcastAppLinks);
            if (!mUm.isAdminUser() || !isCellBroadcastAppLinkEnabled
                    || mUm.hasUserRestriction(UserManager.DISALLOW_CONFIG_CELL_BROADCASTS)) {
                PreferenceScreen root = getPreferenceScreen();
                Preference ps = findPreference(BUTTON_CELL_BROADCAST_SETTINGS);
                if (ps != null) {
                    root.removePreference(ps);
                }
            }

            // Get the networkMode from Settings.System and displays it
            mButtonDataRoam.setChecked(mPhone.getDataRoamingEnabled());
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", settingsNetworkMode = " + settingsNetworkMode);
            mButtonEnabledNetworks.setValue(Integer.toString(settingsNetworkMode));
            mButtonPreferredNetworkMode.setValue(Integer.toString(settingsNetworkMode));
            UpdatePreferredNetworkModeSummary(settingsNetworkMode);
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Start Call UpdateEnabledNetworksValueAndSummary settingsNetworkMode = " + settingsNetworkMode);
            UpdateEnabledNetworksValueAndSummary(settingsNetworkMode);
            // Display preferred network type based on what modem returns b/18676277
            /// M: no need set mode here
            //mPhone.setPreferredNetworkType(settingsNetworkMode, mHandler
            //        .obtainMessage(MyHandler.MESSAGE_SET_PREFERRED_NETWORK_TYPE));

            /**
             * Enable/disable depending upon if there are any active subscriptions.
             *
             * I've decided to put this enable/disable code at the bottom as the
             * code above works even when there are no active subscriptions, thus
             * putting it afterwards is a smaller change. This can be refined later,
             * but you do need to remember that this all needs to work when subscriptions
             * change dynamically such as when hot swapping sims.

            boolean hasActiveSubscriptions = hasActiveSubscriptions();
            TelephonyManager tm = (TelephonyManager) getSystemService(
                    Context.TELEPHONY_SERVICE);
            boolean canChange4glte = (tm.getCallState() == TelephonyManager.CALL_STATE_IDLE) &&
                    ImsManager.isNonTtyOrTtyOnVolteEnabled(getApplicationContext()) &&
                    carrierConfig.getBoolean(
                            CarrierConfigManager.KEY_EDITABLE_ENHANCED_4G_LTE_BOOL);
            boolean useVariant4glteTitle = carrierConfig.getBoolean(
                    CarrierConfigManager.KEY_ENHANCED_4G_LTE_TITLE_VARIANT_BOOL);
            int enhanced4glteModeTitleId = useVariant4glteTitle ?
                    R.string.enhanced_4g_lte_mode_title_variant :
                    R.string.enhanced_4g_lte_mode_title;
            */
            mButtonDataRoam.setDisabledByAdmin(false);
            //mButtonDataRoam.setEnabled(hasActiveSubscriptions);
            if (mButtonDataRoam.isEnabled()) {
                if (RestrictedLockUtils.hasBaseUserRestriction(context,
                        UserManager.DISALLOW_DATA_ROAMING, UserHandle.myUserId())) {
                    mButtonDataRoam.setEnabled(false);
                } else {
                    mButtonDataRoam.checkRestrictionAndSetDisabled(
                            UserManager.DISALLOW_DATA_ROAMING);
                }
            }
            /*
            mButtonPreferredNetworkMode.setEnabled(hasActiveSubscriptions);
            mButtonEnabledNetworks.setEnabled(hasActiveSubscriptions);
            mButton4glte.setTitle(enhanced4glteModeTitleId);
            mButton4glte.setEnabled(hasActiveSubscriptions && canChange4glte);
            mLteDataServicePref.setEnabled(hasActiveSubscriptions);
            Preference ps;
            PreferenceScreen root = getPreferenceScreen();
            ps = findPreference(BUTTON_CELL_BROADCAST_SETTINGS);
            if (ps != null) {
                ps.setEnabled(hasActiveSubscriptions);
            }
            ps = findPreference(BUTTON_APN_EXPAND_KEY);
            if (ps != null) {
                ps.setEnabled(hasActiveSubscriptions);
            }
            ps = findPreference(BUTTON_OPERATOR_SELECTION_EXPAND_KEY);
            if (ps != null) {
                ps.setEnabled(hasActiveSubscriptions);
            }
            ps = findPreference(BUTTON_CARRIER_SETTINGS_KEY);
            if (ps != null) {
                ps.setEnabled(hasActiveSubscriptions);
            }
            ps = findPreference(BUTTON_CDMA_SYSTEM_SELECT_KEY);
            if (ps != null) {
                ps.setEnabled(hasActiveSubscriptions);
            }*/
            /// Add for cmcc open market @{
            mOmEx.updateNetworkTypeSummary(mButtonEnabledNetworks);
            /// @}
            /// M: Add for L+W DSDS.
            if (ExtensionManager.getMobileNetworkSettingsExt().isNetworkModeSettingNeeded()) {
                updateNetworkModeForLwDsds();
            }

            /// M: Add for Plug-in @{
            if (mButtonEnabledNetworks != null) {
                log("Enter plug-in update updateNetworkTypeSummary - Enabled again!");
                ExtensionManager.getMobileNetworkSettingsExt()
                        .updateNetworkTypeSummary(mButtonEnabledNetworks);
            }
            /// @}
        }

        @Override
        public void onPause() {
            /// M: For plugin to update UI
            ExtensionManager.getMobileNetworkSettingsExt().onPause();
            super.onPause();
            if (DBG) {
                log("onPause");
            }
        }

        /**
         * Implemented to support onPreferenceChangeListener to look for preference
         * changes specifically on CLIR.
         *
         * @param preference is the preference to be changed, should be mButtonCLIR.
         * @param objValue should be the value of the selection, NOT its localized
         * display value.
         */
        public boolean onPreferenceChange(Preference preference, Object objValue) {
            final int phoneSubId = mPhone.getSubId();
						////android.util.Log.d("ChenMin0112", "" + " " + "onPreferenceChange 1096 (String) objValue = " + (String) objValue);
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", (String) objValue = " + (String) objValue);
            if (onPreferenceChangeMTK(preference, objValue)) {
                return true;
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            if (preference == mButtonPreferredNetworkMode) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                //NOTE onPreferenceChange seems to be called even if there is no change
                //Check if the button value is changed from the System.Setting
                mButtonPreferredNetworkMode.setValue((String) objValue);
                int buttonNetworkMode;
                buttonNetworkMode = Integer.parseInt((String) objValue);
                int settingsNetworkMode = android.provider.Settings.Global.getInt(
                        mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                        preferredNetworkMode);
                log("onPreferenceChange buttonNetworkMode:"
                    + buttonNetworkMode + " settingsNetworkMode:" + settingsNetworkMode);
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", buttonNetworkMode = " + buttonNetworkMode + ", settingsNetworkMode = " + settingsNetworkMode);
                if (buttonNetworkMode != settingsNetworkMode) {
                    int modemNetworkMode;
                    // if new mode is invalid ignore it
                    switch (buttonNetworkMode) {
                        case Phone.NT_MODE_WCDMA_PREF:
                        case Phone.NT_MODE_GSM_ONLY:
                        case Phone.NT_MODE_WCDMA_ONLY:
                        case Phone.NT_MODE_GSM_UMTS:
                        case Phone.NT_MODE_CDMA:
                        case Phone.NT_MODE_CDMA_NO_EVDO:
                        case Phone.NT_MODE_EVDO_NO_CDMA:
                        case Phone.NT_MODE_GLOBAL:
                        case Phone.NT_MODE_LTE_CDMA_AND_EVDO:
                        case Phone.NT_MODE_LTE_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_ONLY:
                        case Phone.NT_MODE_LTE_WCDMA:
                        case Phone.NT_MODE_TDSCDMA_ONLY:
                        case Phone.NT_MODE_TDSCDMA_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA:
                        case Phone.NT_MODE_TDSCDMA_GSM:
                        case Phone.NT_MODE_LTE_TDSCDMA_GSM:
                        case Phone.NT_MODE_TDSCDMA_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_GSM_WCDMA:
                        case Phone.NT_MODE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                            // This is one of the modes we recognize
                            modemNetworkMode = buttonNetworkMode;
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            break;
                        default:
                            loge("Invalid Network Mode (" + buttonNetworkMode +
                                    ") chosen. Ignore.");
                            return true;
                    }

                    mButtonPreferredNetworkMode.setValue(Integer.toString(modemNetworkMode));
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", mButtonPreferredNetworkMode.getEntry() = " + mButtonPreferredNetworkMode.getEntry() + ", buttonNetworkMode = " + buttonNetworkMode); 
                    mButtonPreferredNetworkMode.setSummary(mButtonPreferredNetworkMode.getEntry());

                    /// M: 03100374, need to revert the network mode if set fail
                    mPreNetworkMode = settingsNetworkMode;
										
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Settings.Global.putInt buttonNetworkMode = " + buttonNetworkMode);
                    android.provider.Settings.Global.putInt(
                            mPhone.getContext().getContentResolver(),
                            android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                            buttonNetworkMode);
                    if (DBG) {
                        log("setPreferredNetworkType, networkType: " + modemNetworkMode);
                    }
                    //Set the modem network mode
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", MESSAGE_SET_PREFERRED_NETWORK_TYPE ======================================");//here
                    mPhone.setPreferredNetworkType(modemNetworkMode, mHandler
                            .obtainMessage(MyHandler.MESSAGE_SET_PREFERRED_NETWORK_TYPE));
                }
            } else if (preference == mButtonEnabledNetworks) {//here
								////android.util.Log.d("ChenMin0112", "" + " " + "onPreferenceChange 1166 (String) objValue = " + (String) objValue);
								
								String tempValue = (String) objValue;
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", tempValue = " + tempValue);
								//jiangdanbanben
								/*if (tempValue.trim().equals(String.valueOf("9"))) {
									SystemProperties.set("persist.sys.signaltype", "5");
								}	else if (tempValue.trim().equals("0")) {
									SystemProperties.set("persist.sys.signaltype", "4");								
								}	else if (tempValue.trim().equals("1")) {
									SystemProperties.set("persist.sys.signaltype", "3");								
								}*/	
								
								//fuzabanben
								if (tempValue.trim().equals(String.valueOf(ADD_5G))) {
									signaltype = "5";
									SystemProperties.set("persist.sys.signaltype", "5");
									objValue = (Object)String.valueOf(Phone.NT_MODE_LTE_GSM_WCDMA);
									//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", tempValue = " + tempValue);
									Settings.Global.putString(mPhone.getContext().getContentResolver(), Settings.Global.SIM_PIN, "5");
								}	else if (tempValue.trim().equals("9")) {
									signaltype = "4";
									SystemProperties.set("persist.sys.signaltype", "4");
									Settings.Global.putString(mPhone.getContext().getContentResolver(), Settings.Global.SIM_PIN, "4");								
								}	else if (tempValue.trim().equals("0")) {
									signaltype = "3";
									SystemProperties.set("persist.sys.signaltype", "3");
									Settings.Global.putString(mPhone.getContext().getContentResolver(), Settings.Global.SIM_PIN, "3");								
								}										
								
								
				    		Intent intent = new Intent("android.intent.action.updatesignaltype");   
				    		intent.setComponent(new ComponentName("com.mediatek.changeanimation", "com.mediatek.changeanimation.updateNvRAMForSign"));
    		 
				        getApplicationContext().sendBroadcast(intent);				
								
								signaltype = SystemProperties.get("persist.sys.signaltype", "4").trim();//
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", signaltype = " + signaltype);
								//android.util.Log.d("ChenMin0721", " onPreferenceChange 1122 signaltype = " + signaltype);
																			
								
                mButtonEnabledNetworks.setValue((String) objValue);
                int buttonNetworkMode;
                buttonNetworkMode = Integer.parseInt((String) objValue);
                if (DBG) log("buttonNetworkMode: " + buttonNetworkMode);
                int settingsNetworkMode = android.provider.Settings.Global.getInt(
                        mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                        preferredNetworkMode);

                if (DBG) {
                    log("buttonNetworkMode: " + buttonNetworkMode +
                        "settingsNetworkMode: " + settingsNetworkMode);
                }
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", buttonNetworkMode = " + buttonNetworkMode + ", settingsNetworkMode = " + settingsNetworkMode + ", signaltype = " + signaltype);
                if (buttonNetworkMode != settingsNetworkMode ||
                        ExtensionManager.getMobileNetworkSettingsExt().isNetworkChanged(
                            mButtonEnabledNetworks, buttonNetworkMode, settingsNetworkMode,
                            mPhone) || (signaltype.trim().equals("5")) || (buttonNetworkMode == 9 && signaltype.trim().equals("4"))) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    int modemNetworkMode;
                    // if new mode is invalid ignore it
                    switch (buttonNetworkMode) {
                        case Phone.NT_MODE_WCDMA_PREF:
                        case Phone.NT_MODE_GSM_ONLY:
                        case Phone.NT_MODE_LTE_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA:
                        case Phone.NT_MODE_CDMA:
                        case Phone.NT_MODE_CDMA_NO_EVDO:
                        case Phone.NT_MODE_LTE_CDMA_AND_EVDO:
                        case Phone.NT_MODE_TDSCDMA_ONLY:
                        case Phone.NT_MODE_TDSCDMA_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA:
                        case Phone.NT_MODE_LTE_WCDMA:
                        case Phone.NT_MODE_TDSCDMA_GSM:
                        case Phone.NT_MODE_LTE_TDSCDMA_GSM:
                        case Phone.NT_MODE_TDSCDMA_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_GSM_WCDMA:
                        case Phone.NT_MODE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                        case Phone.NT_MODE_LTE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                        case Phone.NT_MODE_WCDMA_ONLY:
                        case Phone.NT_MODE_LTE_ONLY:
                        /// M: Add for C2K
                        case Phone.NT_MODE_GLOBAL:
												case ADD_5G:
                            // This is one of the modes we recognize
                            modemNetworkMode = buttonNetworkMode;
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", modemNetworkMode = " + modemNetworkMode);
                            break;
                        default:
                            loge("Invalid Network Mode (" + buttonNetworkMode +
                                    ") chosen. Ignore.");
                            return true;
                    }
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", buttonNetworkMode = " + buttonNetworkMode + ", phoneSubId = " + phoneSubId);
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Start Call UpdateEnabledNetworksValueAndSummary settingsNetworkMode = " + settingsNetworkMode);
                    UpdateEnabledNetworksValueAndSummary(buttonNetworkMode);

                    /// M: 03100374, need to revert the network mode if set fail
                    mPreNetworkMode = settingsNetworkMode;

										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", mPreNetworkMode = " + mPreNetworkMode + ", buttonNetworkMode = " + buttonNetworkMode + ", settingsNetworkMode = " + settingsNetworkMode);
                    if (ExtensionManager.getMobileNetworkSettingsExt().isNetworkUpdateNeeded(
                            mButtonEnabledNetworks,
                            buttonNetworkMode,
                            settingsNetworkMode,
                            mPhone,
                            mPhone.getContext().getContentResolver(),
                            phoneSubId, mHandler)) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Start Call UpdateEnabledNetworksValueAndSummary");//here
                        UpdateEnabledNetworksValueAndSummary(buttonNetworkMode);
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Settings.Global.putInt buttonNetworkMode = " + buttonNetworkMode + ", phoneSubId = " + phoneSubId + ", ==========================================================");//here

												if ((signaltype.trim().equals("5")) || (signaltype.trim().equals("4"))) {
													//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + " 88888888888888888888888=========================");
	                        android.provider.Settings.Global.putInt(mPhone.getContext().
	                                getContentResolver(),
	                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE +
	                                phoneSubId,
	                                1);
																	
	                        mPhone.setPreferredNetworkType(1, mHandler
	                                .obtainMessage(MyHandler.MESSAGE_SET_PREFERRED_NETWORK_TYPE));																	
																	
													try {
														Thread.sleep(1500);
													} catch (InterruptedException e2) {
														// TODO Auto-generated catch block
														e2.printStackTrace();
													}	
																													
	                        android.provider.Settings.Global.putInt(mPhone.getContext().
	                                getContentResolver(),
	                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE +
	                                phoneSubId,
	                                buttonNetworkMode);		
																	
	                        mPhone.setPreferredNetworkType(modemNetworkMode, mHandler
	                                .obtainMessage(MyHandler.MESSAGE_SET_PREFERRED_NETWORK_TYPE));
																
													try {
														Thread.sleep(1500);
													} catch (InterruptedException e2) {
														// TODO Auto-generated catch block
														e2.printStackTrace();
													}																	
																																															
												} else {
		                        android.provider.Settings.Global.putInt(mPhone.getContext().
		                                getContentResolver(),
		                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE +
		                                phoneSubId,
		                                buttonNetworkMode);
													
												}

                        //if (DBG) {
                            log("setPreferredNetworkType, networkType: " + modemNetworkMode);
                        //}
                        //Set the modem network mode
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", MESSAGE_SET_PREFERRED_NETWORK_TYPE ======================================");//here
                        if (!signaltype.trim().equals("5") && !signaltype.trim().equals("4")) {
													//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + " 99999999999999999999999999999=========================");
													mPhone.setPreferredNetworkType(modemNetworkMode, mHandler
	                                .obtainMessage(MyHandler.MESSAGE_SET_PREFERRED_NETWORK_TYPE));													
												}

                    }
                }
            } else if (preference == mButton4glte) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                SwitchPreference enhanced4gModePref = (SwitchPreference) preference;
                boolean enhanced4gMode = !enhanced4gModePref.isChecked();
                enhanced4gModePref.setChecked(enhanced4gMode);
                MtkImsManager.setEnhanced4gLteModeSetting(this, enhanced4gModePref.isChecked(),
                        mPhone.getPhoneId());
            } else if (preference == mButtonDataRoam) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                if (DBG) log("onPreferenceTreeClick: preference == mButtonDataRoam.");

                //normally called on the toggle click
                if (!mButtonDataRoam.isChecked()) {
                    // First confirm with a warning dialog about charges
                    mOkClicked = false;
                    /// M:Add for plug-in @{
                    /* Google Code, delete by MTK
                    new AlertDialog.Builder(this).setMessage(
                            getResources().getString(R.string.roaming_warning))
                            .setTitle(android.R.string.dialog_alert_title)
                    */
                    AlertDialog.Builder builder = new AlertDialog.Builder(this);
                    builder.setMessage(getResources().getString(R.string.roaming_warning))
                            .setTitle(android.R.string.dialog_alert_title);
                    ExtensionManager.getMobileNetworkSettingsExt().customizeAlertDialog(
                            mButtonDataRoam, builder);
                    builder.setIconAttribute(android.R.attr.alertDialogIcon)
                            .setPositiveButton(android.R.string.yes, this)
                            .setNegativeButton(android.R.string.no, this)
                            .show()
                            .setOnDismissListener(this);
                    /// @}
                } else {
                    mPhone.setDataRoamingEnabled(false);
                }
            } else {
							//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
						}
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", END =================================================");
            /// Add for Plug-in @{
            ExtensionManager.getMobileNetworkSettingsExt().onPreferenceChange(preference, objValue);
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            /// @}
            //updateBody();
            // always let the preference setting proceed.
            return true;
        }

        private class MyHandler extends Handler {

            static final int MESSAGE_SET_PREFERRED_NETWORK_TYPE = 0;

            @Override
            public void handleMessage(Message msg) {
                switch (msg.what) {
                    case MESSAGE_SET_PREFERRED_NETWORK_TYPE:
                        handleSetPreferredNetworkTypeResponse(msg);
                        break;
                }
            }

            private void handleSetPreferredNetworkTypeResponse(Message msg) {
                /// M: 03100374 restore network mode in case set fail
                restorePreferredNetworkTypeIfNeeded(msg);
                if (isDestroyed()) {
                    // Access preferences of activity only if it is not destroyed
                    // or if fragment is not attached to an activity.
                    return;
                }

                AsyncResult ar = (AsyncResult) msg.obj;
                final int phoneSubId = mPhone.getSubId();

                if (ar.exception == null) {
                    int networkMode;
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (getPreferenceScreen().findPreference(
                            BUTTON_PREFERED_NETWORK_MODE) != null)  {
                        networkMode =  Integer.parseInt(mButtonPreferredNetworkMode.getValue());
                        if (DBG) {
                            log("handleSetPreferredNetwrokTypeResponse1: networkMode:" +
                                    networkMode);
                        }
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", phoneSubId = " + phoneSubId +", Settings.Global.putInt networkMode = " + networkMode);
                        android.provider.Settings.Global.putInt(
                                mPhone.getContext().getContentResolver(),
                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE
                                        + phoneSubId,
                                networkMode);
                    }
                    if (getPreferenceScreen().findPreference(BUTTON_ENABLED_NETWORKS_KEY) != null) {
                        networkMode = Integer.parseInt(mButtonEnabledNetworks.getValue());
                        if (DBG) {
                            log("handleSetPreferredNetwrokTypeResponse2: networkMode:" +
                                    networkMode);
                        }
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Settings.Global.putInt networkMode = " + networkMode + ", signaltype = " + signaltype + ", ==============================================================");
												signaltype = SystemProperties.get("persist.sys.signaltype", "4").trim();//
												if ((signaltype.trim().equals("5"))) {
													networkMode = 9;
													//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", phoneSubId = " + phoneSubId +", networkMode = " + networkMode);	
	                        android.provider.Settings.Global.putInt(
	                                mPhone.getContext().getContentResolver(),
	                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE
	                                        + phoneSubId,
	                                1);
																		
													try {
														Thread.sleep(1500);
													} catch (InterruptedException e2) {
														// TODO Auto-generated catch block
														e2.printStackTrace();
													}	
																														
	                        android.provider.Settings.Global.putInt(
	                                mPhone.getContext().getContentResolver(),
	                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE
	                                        + phoneSubId,
	                                networkMode);																										
												} else {
	                        android.provider.Settings.Global.putInt(
	                                mPhone.getContext().getContentResolver(),
	                                android.provider.Settings.Global.PREFERRED_NETWORK_MODE
	                                        + phoneSubId,
	                                networkMode);																							
												}
																							

                    }
                    log("Start Network updated intent");
                    Intent intent = new Intent(TelephonyUtils.ACTION_NETWORK_CHANGED);
                    sendBroadcast(intent);
                } else {
                    Log.i(LOG_TAG, "handleSetPreferredNetworkTypeResponse:" +
                            "exception in setting network mode.");
                    updatePreferredNetworkUIFromDb();
                }
            }
        }

        private void updatePreferredNetworkUIFromDb() {
            final int phoneSubId = mPhone.getSubId();

            int settingsNetworkMode = android.provider.Settings.Global.getInt(
                    mPhone.getContext().getContentResolver(),
                    android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                    preferredNetworkMode);

            if (DBG) {
                log("updatePreferredNetworkUIFromDb: settingsNetworkMode = " +
                        settingsNetworkMode);
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", settingsNetworkMode = " + settingsNetworkMode +", Start Call UpdatePreferredNetworkModeSummary");
            UpdatePreferredNetworkModeSummary(settingsNetworkMode);
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Start Call UpdateEnabledNetworksValueAndSummary settingsNetworkMode = " + settingsNetworkMode);
            UpdateEnabledNetworksValueAndSummary(settingsNetworkMode);
            // changes the mButtonPreferredNetworkMode accordingly to settingsNetworkMode
            mButtonPreferredNetworkMode.setValue(Integer.toString(settingsNetworkMode));
        }

        private void UpdatePreferredNetworkModeSummary(int NetworkMode) {
            // M: if is not 3/4G phone, init the preference with gsm only type @{
            if (!isCapabilityPhone(mPhone)) {
                NetworkMode = Phone.NT_MODE_GSM_ONLY;
                log("init PreferredNetworkMode with gsm only");
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", NetworkMode = " + NetworkMode);
            // @}
            switch (NetworkMode) {
                case Phone.NT_MODE_TDSCDMA_GSM_WCDMA:
                case Phone.NT_MODE_TDSCDMA_GSM:
                case Phone.NT_MODE_WCDMA_PREF://0
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_wcdma_perf_summary);
                    break;
                case Phone.NT_MODE_GSM_ONLY://1
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_gsm_only_summary);
                    break;
                case Phone.NT_MODE_TDSCDMA_WCDMA:
                case Phone.NT_MODE_WCDMA_ONLY:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_wcdma_only_summary);
                    break;
                case Phone.NT_MODE_GSM_UMTS:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_gsm_wcdma_summary);
                    break;
                case Phone.NT_MODE_CDMA:
                    switch (mPhone.getLteOnCdmaMode()) {
                        case PhoneConstants.LTE_ON_CDMA_TRUE:
                            mButtonPreferredNetworkMode.setSummary(
                                    R.string.preferred_network_mode_cdma_summary);
                            break;
                        case PhoneConstants.LTE_ON_CDMA_FALSE:
                        default:
                            mButtonPreferredNetworkMode.setSummary(
                                    R.string.preferred_network_mode_cdma_evdo_summary);
                            break;
                    }
                    break;
                case Phone.NT_MODE_CDMA_NO_EVDO:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_cdma_only_summary);
                    break;
                case Phone.NT_MODE_EVDO_NO_CDMA:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_evdo_only_summary);
                    break;
                case Phone.NT_MODE_LTE_TDSCDMA:
                case Phone.NT_MODE_LTE_ONLY:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_lte_summary);
                    break;
                case Phone.NT_MODE_LTE_TDSCDMA_GSM:
                case Phone.NT_MODE_LTE_TDSCDMA_GSM_WCDMA:
                case Phone.NT_MODE_LTE_GSM_WCDMA://9
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_lte_gsm_wcdma_summary);
                    break;
                case Phone.NT_MODE_LTE_CDMA_AND_EVDO:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_lte_cdma_evdo_summary);
                    break;
                case Phone.NT_MODE_TDSCDMA_ONLY:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_tdscdma_summary);
                    break;
                case Phone.NT_MODE_LTE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                case Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA:
                    if (mPhone.getPhoneType() == PhoneConstants.PHONE_TYPE_CDMA ||
                            mIsGlobalCdma ||
                            isWorldMode()) {
                        mButtonPreferredNetworkMode.setSummary(
                                R.string.preferred_network_mode_global_summary);
                    } else {
                        mButtonPreferredNetworkMode.setSummary(
                                R.string.preferred_network_mode_lte_summary);
                    }
                    break;
                case Phone.NT_MODE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                case Phone.NT_MODE_GLOBAL:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_cdma_evdo_gsm_wcdma_summary);
                    break;
                case Phone.NT_MODE_LTE_TDSCDMA_WCDMA:
                case Phone.NT_MODE_LTE_WCDMA://
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_lte_wcdma_summary);
                    break;
                default:
                    mButtonPreferredNetworkMode.setSummary(
                            R.string.preferred_network_mode_global_summary);
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            /// Add for Plug-in @{
            ExtensionManager.getMobileNetworkSettingsExt()
                    .updateNetworkTypeSummary(mButtonPreferredNetworkMode);
            /// @}
            /// Add for cmcc open market @{
            mOmEx.updateNetworkTypeSummary(mButtonPreferredNetworkMode);
            /// @}
        }

        private void UpdateEnabledNetworksValueAndSummary(int NetworkMode) {
            Log.d(LOG_TAG, "NetworkMode: " + NetworkMode);
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            // M: if is not 3/4G phone, init the preference with gsm only type @{
            if (!isCapabilityPhone(mPhone)) {
                NetworkMode = Phone.NT_MODE_GSM_ONLY;
                log("init EnabledNetworks with gsm only");
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", NetworkMode = " + NetworkMode);
            // @}
            switch (NetworkMode) {
                case Phone.NT_MODE_TDSCDMA_WCDMA:
                case Phone.NT_MODE_TDSCDMA_GSM_WCDMA:
                case Phone.NT_MODE_TDSCDMA_GSM:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonEnabledNetworks.setValue(
                            Integer.toString(Phone.NT_MODE_TDSCDMA_GSM_WCDMA));
                    mButtonEnabledNetworks.setSummary(R.string.network_3G);
                    break;
                case Phone.NT_MODE_WCDMA_ONLY:
                case Phone.NT_MODE_GSM_UMTS:
                case Phone.NT_MODE_WCDMA_PREF://0
                    if (SystemProperties.get("ro.mtk_subsidy_lock_support", "0").equals("1") &&
                            !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        if (NetworkMode == Phone.NT_MODE_WCDMA_ONLY) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_WCDMA_ONLY));
                            mButtonEnabledNetworks.setSummary(R.string.wcdma_only_mode);
                        } else {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_WCDMA_PREF));
                            mButtonEnabledNetworks.setSummary(R.string.gsm_wcdma_mode);
                        }
                    } else if (!mIsGlobalCdma) {//here
					android.util.Log.d("MobileNetworkSettings.java", "kkh111  NT_MODE_LTE_GSM_WCDMA = " + Integer.toString(Phone.NT_MODE_LTE_GSM_WCDMA) + "  NT_MODE_WCDMA_PREF = " + Integer.toString(Phone.NT_MODE_WCDMA_PREF));
                        if (signaltype.trim().equals("5")) {
                        mButtonEnabledNetworks.setValue(
	                                Integer.toString(ADD_5G));
	                        mButtonEnabledNetworks.setSummary(R.string.network_5G);											
						} else if (signaltype.trim().equals("4")) {
							mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_WCDMA_PREF));
	                        mButtonEnabledNetworks.setSummary(R.string.network_4GTEMP);							
						} else {
							mButtonEnabledNetworks.setValue(
	                                Integer.toString(Phone.NT_MODE_WCDMA_PREF));
	                        mButtonEnabledNetworks.setSummary(R.string.network_3G);
						}/////////////////////////////////////////////////////
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA));
                        mButtonEnabledNetworks.setSummary(R.string.network_global);
                    }
                    break;
                case Phone.NT_MODE_GSM_ONLY://1
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (SystemProperties.get("ro.mtk_subsidy_lock_support", "0").equals("1") &&
                            !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_GSM_ONLY));
                        mButtonEnabledNetworks.setSummary(R.string.gsm_only_mode);
                    } else if (!mIsGlobalCdma) {//here
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_GSM_ONLY));
                        mButtonEnabledNetworks.setSummary(R.string.network_2G);
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA));
                        mButtonEnabledNetworks.setSummary(R.string.network_global);
                    }
                    break;
                case Phone.NT_MODE_LTE_GSM_WCDMA://9
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (isWorldMode()) {//not here
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setSummary(
                                R.string.preferred_network_mode_lte_gsm_umts_summary);
                        controlCdmaOptions(false);
                        controlGsmOptions(true);
                        break;
                    } else if (SystemProperties.get("ro.mtk_subsidy_lock_support",
                                "0").equals("1") &&
                                !SystemProperties.get("persist.subsidylock", "0").equals("2")) {//not here
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            /// Add for RJIL Subsidy lock Settings @{
                            mButtonEnabledNetworks.setValue(
                                    Integer.toString(Phone.NT_MODE_LTE_GSM_WCDMA));
                            mButtonEnabledNetworks.setSummary(R.string.network_lte_preferred);
                            /// @}
                            break;
                    }
                case Phone.NT_MODE_LTE_ONLY:
                case Phone.NT_MODE_LTE_WCDMA:
								case ADD_5G:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (!mIsGlobalCdma) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        /// Add for RJIL Subsidy lock Settings @{
                        if (SystemProperties.get("ro.mtk_subsidy_lock_support", "0").equals("1") &&
                                !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setValue(
                                    Integer.toString(Phone.NT_MODE_LTE_ONLY));
                            mButtonEnabledNetworks.setSummary(R.string.network_lte_only);
                            /// @}
                        } else {//here
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", network_4G");
                            
														if (signaltype.trim().equals("4")) {
																mButtonEnabledNetworks.setValue(Integer.toString(Phone.NT_MODE_LTE_GSM_WCDMA));
		                            mButtonEnabledNetworks.setSummary((mShow4GForLTE == true) ? R.string.network_4GTEMP : R.string.network_lte);														
														} else {
																mButtonEnabledNetworks.setValue(Integer.toString(ADD_5G));
		                            mButtonEnabledNetworks.setSummary((mShow4GForLTE == true) ? R.string.network_5G : R.string.network_lte);														
														}

                        }
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA));
                        mButtonEnabledNetworks.setSummary(R.string.network_global);
                    }
                    break;
                case Phone.NT_MODE_LTE_CDMA_AND_EVDO:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (isWorldMode()) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setSummary(
                                R.string.preferred_network_mode_lte_cdma_summary);
                        controlCdmaOptions(true);
                        controlGsmOptions(false);
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_CDMA_AND_EVDO));
                        mButtonEnabledNetworks.setSummary(R.string.network_lte);
                    }
                    break;
                case Phone.NT_MODE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonEnabledNetworks.setValue(
                            Integer.toString(Phone.NT_MODE_TDSCDMA_CDMA_EVDO_GSM_WCDMA));
                    mButtonEnabledNetworks.setSummary(R.string.network_3G);
                    break;
                case Phone.NT_MODE_CDMA:
                case Phone.NT_MODE_EVDO_NO_CDMA:
                case Phone.NT_MODE_GLOBAL:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    /// M: For C2K @{
                    if (isC2kLteSupport()) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        log("Update value to Global for c2k project");
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_GLOBAL));
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_CDMA));
                    }
                    /// @}

                    mButtonEnabledNetworks.setSummary(R.string.network_3G);
                    break;
                case Phone.NT_MODE_CDMA_NO_EVDO:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonEnabledNetworks.setValue(
                            Integer.toString(Phone.NT_MODE_CDMA_NO_EVDO));
                    mButtonEnabledNetworks.setSummary(R.string.network_1x);
                    break;
                case Phone.NT_MODE_TDSCDMA_ONLY:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    mButtonEnabledNetworks.setValue(
                            Integer.toString(Phone.NT_MODE_TDSCDMA_ONLY));
                    mButtonEnabledNetworks.setSummary(R.string.network_3G);
                    break;
                case Phone.NT_MODE_LTE_TDSCDMA_GSM:
                case Phone.NT_MODE_LTE_TDSCDMA_GSM_WCDMA:
                case Phone.NT_MODE_LTE_TDSCDMA:
                case Phone.NT_MODE_LTE_TDSCDMA_WCDMA:
                case Phone.NT_MODE_LTE_TDSCDMA_CDMA_EVDO_GSM_WCDMA:
                case Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (isSupportTdscdma()) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_TDSCDMA_CDMA_EVDO_GSM_WCDMA));
                        mButtonEnabledNetworks.setSummary(R.string.network_lte);
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        if (isWorldMode()) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            controlCdmaOptions(true);
                            controlGsmOptions(false);
                        }
                        mButtonEnabledNetworks.setValue(
                                Integer.toString(Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA));
                        if (mPhone.getPhoneType() == PhoneConstants.PHONE_TYPE_CDMA ||
                                mIsGlobalCdma ||
                                isWorldMode()) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setSummary(R.string.network_global);
                        } else {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            if (SystemProperties.get(
                                    "ro.mtk_subsidy_lock_support", "0").equals("1") &&
                                    !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
																//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                                /// Add for RJIL Subsidy lock Settings @{
                                mButtonEnabledNetworks.setValue(
                                        Integer.toString(Phone.NT_MODE_LTE_GSM_WCDMA));
                                mButtonEnabledNetworks.setSummary(R.string.network_lte_preferred);
                                /// @}
                            } else {
																//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", network_4G");
                                mButtonEnabledNetworks.setSummary((mShow4GForLTE == true)
                                        ? R.string.network_4GTEMP : R.string.network_lte);
                            }

                        }
                    }
                    break;
                default:
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    String errMsg = "Invalid Network Mode (" + NetworkMode + "). Ignore.";
                    loge(errMsg);
                    mButtonEnabledNetworks.setSummary(errMsg);
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            ExtensionManager.getMobileNetworkSettingsExt().
            updatePreferredNetworkValueAndSummary(mButtonEnabledNetworks, NetworkMode);
            /// Add for Plug-in @{
            if (mButtonEnabledNetworks != null) {
                log("Enter plug-in update updateNetworkTypeSummary - Enabled.");
                ExtensionManager.getMobileNetworkSettingsExt()
                        .updateNetworkTypeSummary(mButtonEnabledNetworks);
                /// Add for cmcc open market @{
                mOmEx.updateNetworkTypeSummary(mButtonEnabledNetworks);
                /// @}
            }
            /// @}
        }

        @Override
        public void onActivityResult(int requestCode, int resultCode, Intent data) {
            switch (requestCode) {
                case REQUEST_CODE_EXIT_ECM:
                    Boolean isChoiceYes = data.getBooleanExtra(
                            EmergencyCallbackModeExitDialog.EXTRA_EXIT_ECM_RESULT, false);
                    if (isChoiceYes && mClickedPreference != null) {
                        // If the phone exits from ECM mode, show the CDMA Options
                        mCdmaOptions.showDialog(mClickedPreference);
                    } else {
                        // do nothing
                    }
                    break;

                default:
                    break;
            }
        }

        private static void log(String msg) {
            Log.d(LOG_TAG, msg);
        }

        private static void loge(String msg) {
            Log.e(LOG_TAG, msg);
        }

        private boolean isWorldMode() {
            boolean worldModeOn = false;
            final TelephonyManager tm =
                    (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            final String configString = getResources().getString(R.string.config_world_mode);

            if (!TextUtils.isEmpty(configString)) {
                String[] configArray = configString.split(";");
                // Check if we have World mode configuration set to True
                // only or config is set to True
                // and SIM GID value is also set and matches to the current SIM GID.
                if (configArray != null &&
                        ((configArray.length == 1 && configArray[0].equalsIgnoreCase("true"))
                                || (configArray.length == 2 && !TextUtils.isEmpty(configArray[1])
                                && tm != null
                                && configArray[1].equalsIgnoreCase(tm.getGroupIdLevel1())))) {
                    worldModeOn = true;
                }
            }

            Log.d(LOG_TAG, "isWorldMode=" + worldModeOn);

            return worldModeOn;
        }

        private void controlGsmOptions(boolean enable) {
            PreferenceScreen prefSet = getPreferenceScreen();
            if (prefSet == null) {
                return;
            }

            if (mGsmUmtsOptions == null) {
                mGsmUmtsOptions = new GsmUmtsOptions(this, prefSet, mPhone.getSubId());
            }
            PreferenceScreen apnExpand =
                    (PreferenceScreen) prefSet.findPreference(BUTTON_APN_EXPAND_KEY);
            PreferenceScreen operatorSelectionExpand =
                    (PreferenceScreen) prefSet.findPreference(BUTTON_OPERATOR_SELECTION_EXPAND_KEY);
            PreferenceScreen carrierSettings =
                    (PreferenceScreen) prefSet.findPreference(BUTTON_CARRIER_SETTINGS_KEY);
            if (apnExpand != null) {
                apnExpand.setEnabled(isWorldMode() || enable);
            }
            if (operatorSelectionExpand != null) {
                if (enable) {
                    operatorSelectionExpand.setEnabled(true);
                } else {
                    prefSet.removePreference(operatorSelectionExpand);
                }
            }
            if (carrierSettings != null) {
                prefSet.removePreference(carrierSettings);
            }
        }

        private void controlCdmaOptions(boolean enable) {
            PreferenceScreen prefSet = getPreferenceScreen();
            if (prefSet == null) {
                return;
            }
            if (enable && mCdmaOptions == null) {
                mCdmaOptions = new CdmaOptions(this, prefSet, mPhone);
            }
            CdmaSystemSelectListPreference systemSelect =
                    (CdmaSystemSelectListPreference) prefSet.findPreference
                            (BUTTON_CDMA_SYSTEM_SELECT_KEY);
            if (systemSelect != null) {
                systemSelect.setEnabled(enable);
            }
        }

        private boolean isSupportTdscdma() {
            /// M: TODO: temple solution for MR1 changes
            /*if (getResources().getBoolean(R.bool.config_support_tdscdma)) {
                return true;
            }

            String operatorNumeric = mPhone.getServiceState().getOperatorNumeric();
            String[] numericArray = getResources().getStringArray(
                    R.array.config_support_tdscdma_roaming_on_networks);
            if (numericArray.length == 0 || operatorNumeric == null) {
                return false;
            }
            for (String numeric : numericArray) {
                if (operatorNumeric.equals(numeric)) {
                    return true;
                }
            }*/
            return false;
        }

        private void dissmissDialog(ListPreference preference) {
            Dialog dialog = null;
            if (preference != null) {
                dialog = preference.getDialog();
                if (dialog != null) {
                    dialog.dismiss();
                }
            }
        }

        // -------------------- Mediatek ---------------------
        // M: Add for cmcc open market
        private MobileNetworkSettingsOmEx mOmEx;
        /// M: add for plmn list
        public static final String BUTTON_PLMN_LIST = "button_plmn_key";
        private static final String BUTTON_CDMA_ACTIVATE_DEVICE_KEY = "cdma_activate_device_key";
        private static final String BUTTON_SPRINT_ROAMING_SETTINGS = "sprint_roaming_settings";
        private static final String ACTION_SUBSIDY_LOCK_STATE_CHANGE =
            "com.mediatek.subsidy_lock.state_change";
        /// M: c2k 4g data only
        private static final String SINGLE_LTE_DATA = "single_lte_data";
        /// M: for screen rotate @{
        private static final String CURRENT_TAB = "current_tab";
        private int mCurrentTab = 0;
        /// @}
        private Preference mPLMNPreference;
        private IntentFilter mIntentFilter;

        /// M: 03100374 restore network mode in case set fail
        private int mPreNetworkMode = -1;
        private boolean mNetworkRegister = false;

        private Dialog mDialog;
        private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (DBG) {
                    log("action: " + action);
                }//
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", action = " + action);
                /// When receive aiplane mode, we would like to finish the activity, for
                //  we can't get the modem capability, and will show the user selected network
                //  mode as summary, this will make user misunderstand.(ALPS01971666)
                if (action.equals(Intent.ACTION_AIRPLANE_MODE_CHANGED)) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    finish();
                } else if (action.equals(MtkTelephonyIntents.ACTION_MSIM_MODE_CHANGED)
                        || action.equals(MtkTelephonyIntents.ACTION_MD_TYPE_CHANGE)
                        || action.equals(MtkTelephonyIntents.ACTION_LOCATED_PLMN_CHANGED)
                        || ExtensionManager.getMobileNetworkSettingsExt()
                                .customizeDualVolteReceiveIntent(action)) {
											//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    updateScreenStatus();
                } else if (action.equals(TelephonyIntents.ACTION_SET_RADIO_CAPABILITY_DONE)) {
											//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    if (DBG) {
                        log("Siwtch done Action ACTION_SET_PHONE_RAT_FAMILY_DONE received ");
                    }
                    mPhone = PhoneUtils.getPhoneUsingSubId(mPhone.getSubId());
                    updateScreenStatus();
                } else if (action.equals(TelephonyIntents.ACTION_RADIO_TECHNOLOGY_CHANGED)) {
                    // When the radio changes (ex: CDMA->GSM), refresh all options.
                    mGsmUmtsOptions = null;
                    mCdmaOptions = null;
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Start Call updateBody");
                    updateBody();
                } else if (action.equals(ACTION_SUBSIDY_LOCK_STATE_CHANGE)) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    finish();
                }
                /// @}
            }
        };

        /**
         * Add Preferences based on customer requirement to preference screen.
         * @param prefSet Preference screen that needs to be updated.
         */
        private void onCreateMTK(PreferenceScreen prefSet) {

            /// M: Add For [MTK_Enhanced4GLTE] @{
            addEnhanced4GLteSwitchPreference(prefSet);
            /// @}
            /// M: Add for plmn list @{
            if ((!FeatureOption.isMtk3gDongleSupport() && FeatureOption.isMtkCtaSet()
                    && !TelephonyUtilsEx.isCDMAPhone(mPhone))
                    /// M: [CT VOLTE]
                    && !(TelephonyUtilsEx.isCtVolteEnabled() && TelephonyUtilsEx.isCt4gSim(mPhone
                            .getSubId()))) {
                if (DBG) {
                    log("---addPLMNList---");
                }
                addPLMNList(prefSet);
            }
            /// M: [CT VOLTE Network UI]
            if (TelephonyUtilsEx.isCtVolteEnabled()
                    && TelephonyUtilsEx.isCt4gSim(mPhone.getSubId())) {
                if (mNetworkRegister) {
                    getContentResolver().unregisterContentObserver(mNetworkObserver);
                }
                getContentResolver().registerContentObserver(
                        Settings.Global.getUriFor(Settings.Global.PREFERRED_NETWORK_MODE +
                        mPhone.getSubId()),
                        true, mNetworkObserver);
                mNetworkRegister = true;
            }

            /// @}
            /// M: Add For C2K OM, OP09 will implement its own cdma network setting @{
            int mainPhoneId = SubscriptionManager.INVALID_PHONE_INDEX;
            IMtkTelephonyEx iTelEx = IMtkTelephonyEx.Stub.asInterface(
                                                    ServiceManager.getService("phoneEx"));
            if (iTelEx != null) {
                try {
                    mainPhoneId = iTelEx.getMainCapabilityPhoneId();
                } catch (RemoteException e) {
                    log("getMainCapabilityPhoneId: remote exception");
                }
            } else {
                log("IMtkTelephonyEx service not ready!");
                mainPhoneId = RadioCapabilitySwitchUtil.getMainCapabilityPhoneId();
            }
            if (FeatureOption.isMtkLteSupport()
                    && (isC2kLteSupport())
                     && ((TelephonyUtilsEx.isCdmaCardInserted(mPhone)
                        || TelephonyUtils.isCTLteTddTestSupport())
                        /// M:[CT VOLTE]
                        || (TelephonyUtilsEx.isCtVolteEnabled()
                                && TelephonyUtilsEx.isCt4gSim(mPhone.getSubId()) &&
                                (!TelephonyUtilsEx.isBothslotCt4gSim(mSubscriptionManager) ||
                                (mainPhoneId == mPhone.getPhoneId()))))
                    && !ExtensionManager.getMobileNetworkSettingsExt().isCtPlugin()) {
                if (mCdmaNetworkSettings != null) {
                    log("CdmaNetworkSettings destroy " + this);
                    mCdmaNetworkSettings.onDestroy();
                    mCdmaNetworkSettings = null;
                }
                mCdmaNetworkSettings = new CdmaNetworkSettings(this, prefSet, mPhone);
                mCdmaNetworkSettings.onResume();
            }
            /// @}

            if (null != mPhone) {
                ExtensionManager.getMobileNetworkSettingsExt()
                    .initOtherMobileNetworkSettings(this, mPhone.getSubId());
            }
            /// Add for cmcc open market @{
            if (mActiveSubInfos.size() > 0) {
                mOmEx.initMobileNetworkSettings(this, convertTabToSlot(mCurrentTab));
            }
            updateScreenStatus();
            /// @}
            /// M: for mtk 3m
            handleC2k3MScreen(prefSet);
            /// M: for mtk 4m
            handleC2k4MScreen(prefSet);
            /// M: for mtk 5m
            handleC2k5MScreen(prefSet);
        }

        /**
         * For [MTK_3SIM].
         * Convert Tab id to Slot id.
         * @param currentTab tab id
         * @return slotId
         */
        private int convertTabToSlot(int currentTab) {
            int slotId = mActiveSubInfos.size() > currentTab ?
                    mActiveSubInfos.get(currentTab).getSimSlotIndex() : 0;
            if (DBG) {
                log("convertTabToSlot: info size=" + mActiveSubInfos.size() +
                        " currentTab=" + currentTab + " slotId=" + slotId);
            }
            return slotId;
        }

        private void initIntentFilter() {
            /// M: for receivers sim lock gemini phone @{
            mIntentFilter = new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED);
            mIntentFilter.addAction(MtkTelephonyIntents.ACTION_MSIM_MODE_CHANGED);
            mIntentFilter.addAction(MtkTelephonyIntents.ACTION_MD_TYPE_CHANGE);
            mIntentFilter.addAction(MtkTelephonyIntents.ACTION_LOCATED_PLMN_CHANGED);
            mIntentFilter.addAction(TelephonyIntents.ACTION_RADIO_TECHNOLOGY_CHANGED);
            ///@}
            /// M: Add for Sim Switch @{
            mIntentFilter.addAction(TelephonyIntents.ACTION_SET_RADIO_CAPABILITY_DONE);
            /// @}
            if (SystemProperties.get("ro.mtk_subsidy_lock_support", "0").equals("1")) {
                mIntentFilter.addAction(ACTION_SUBSIDY_LOCK_STATE_CHANGE);
            }
            ExtensionManager.getMobileNetworkSettingsExt()
                    .customizeDualVolteIntentFilter(mIntentFilter);
        }

        /**
         * Is the phone has 3/4G capability or not.
         * @return true if phone has 3/4G capability
         */
        private boolean isCapabilityPhone(Phone phone) {
            boolean result = phone != null ? ((phone.getRadioAccessFamily()
                    & (RadioAccessFamily.RAF_UMTS | RadioAccessFamily.RAF_LTE)) > 0) : false;
            return result;
        }

        // M: Add for [MTK_Enhanced4GLTE] @{
        // Use our own button instand of Google default one mButton4glte
        private Enhanced4GLteSwitchPreference mEnhancedButton4glte;

        /**
         * Add our switchPreference & Remove google default one.
         * @param preferenceScreen
         */
        private void addEnhanced4GLteSwitchPreference(PreferenceScreen preferenceScreen) {
            int phoneId = SubscriptionManager.getPhoneId(mPhone.getSubId());
            log("[addEnhanced4GLteSwitchPreference] volteEnabled :"
                    + isVolteEnabled());
            if (mButton4glte != null) {
                log("[addEnhanced4GLteSwitchPreference] Remove mButton4glte!");
                preferenceScreen.removePreference(mButton4glte);
            }
            boolean isCtPlugin = ExtensionManager.getMobileNetworkSettingsExt().isCtPlugin();
            log("[addEnhanced4GLteSwitchPreference] ss :" + isCtPlugin);
            if (isVolteEnabled() && !isCtPlugin) {
                int order = mButtonEnabledNetworks.getOrder() + 1;
                mEnhancedButton4glte = new Enhanced4GLteSwitchPreference(this, mPhone.getSubId());
                /// Still use Google's key, title, and summary.
                mEnhancedButton4glte.setKey(BUTTON_4G_LTE_KEY);
                /// M: [CT VOLTE]
                // show "VOLTE" for CT VOLTE SIM
                if (TelephonyUtilsEx.isCtVolteEnabled()
                        && TelephonyUtilsEx.isCtSim(mPhone.getSubId())) {
                    mEnhancedButton4glte.setTitle(R.string.hd_voice_switch_title);
                    mEnhancedButton4glte.setSummary(R.string.hd_voice_switch_summary);
                } else {
                    PersistableBundle carrierConfig =
                    PhoneGlobals.getInstance().getCarrierConfigForSubId(mPhone.getSubId());
                    boolean useVariant4glteTitle = carrierConfig.getBoolean(
                            CarrierConfigManager.KEY_ENHANCED_4G_LTE_TITLE_VARIANT_BOOL);
                    int enhanced4glteModeTitleId = useVariant4glteTitle ?
                            R.string.enhanced_4g_lte_mode_title_variant :
                            R.string.enhanced_4g_lte_mode_title;
                    mEnhancedButton4glte.setTitle(enhanced4glteModeTitleId);
                }
                /// M: [CT VOLTE]
                // show "VOLTE" for CT VOLTE SIM
                if (!TelephonyUtilsEx.isCtVolteEnabled()
                        || !TelephonyUtilsEx.isCtSim(mPhone.getSubId())) {
                /// @}
                    mEnhancedButton4glte.setSummary(R.string.enhanced_4g_lte_mode_summary);
                }
                mEnhancedButton4glte.setOnPreferenceChangeListener(this);
                mEnhancedButton4glte.setOrder(order);
                /// M: Customize the LTE switch preference. @{
                ExtensionManager.getMobileNetworkSettingsExt()
                        .customizeEnhanced4GLteSwitchPreference(this, mEnhancedButton4glte);
                /// @}
            } else {
                mEnhancedButton4glte = null;
            }
        }

        /**
         * Add for update the display of network mode preference.
         * @param enable is the preference or not
         */
        private void updateCapabilityRelatedPreference(boolean enable) {
            // if airplane mode is on or all SIMs closed, should also dismiss dialog
            boolean isNWModeEnabled = enable && isCapabilityPhone(mPhone);
            if (DBG) {
                log("updateNetworkModePreference:isNWModeEnabled = " + isNWModeEnabled);
            }

            updateNetworkModePreference(mButtonPreferredNetworkMode, isNWModeEnabled);
            updateNetworkModePreference(mButtonEnabledNetworks, isNWModeEnabled);
            /// M: Add for L+W DSDS.
            if (ExtensionManager.getMobileNetworkSettingsExt().isNetworkModeSettingNeeded()) {
                updateNetworkModeForLwDsds();
            }
            /// Add for [MTK_Enhanced4GLTE]
            updateEnhanced4GLteSwitchPreference();

            /// Update CDMA network settings
            if (TelephonyUtilsEx.isCDMAPhone(mPhone) && mCdmaNetworkSettings != null) {
                mCdmaNetworkSettings.onResume();
            } else {
                log("updateCapabilityRelatedPreference don't update cdma settings");
            }
        }

        /**
         * Update the subId in mEnhancedButton4glte.
         */
        private void updateEnhanced4GLteSwitchPreference() {
            int phoneId = SubscriptionManager.getPhoneId(mPhone.getSubId());
            if (mEnhancedButton4glte != null) {
                boolean showVolte =
                        (SystemProperties.getInt("persist.mtk_mims_support", 1) == 1 &&
                        ImsManager.isVolteEnabledByPlatform(this) &&
                        TelephonyUtilsEx.getMainPhoneId() == mPhone.getPhoneId()) ||
                        (SystemProperties.getInt("persist.mtk_mims_support", 1) > 1 &&
                        ImsManager.isVolteEnabledByPlatform(this, mPhone.getPhoneId()) &&
                        isCapabilityPhone(mPhone));
                if (ExtensionManager.getMobileNetworkSettingsExt().isEnhancedLTENeedToAdd(
                        showVolte, mPhone.getPhoneId())) {
                    if (findPreference(BUTTON_4G_LTE_KEY) == null) {
                        log("updateEnhanced4GLteSwitchPreference add switcher");
                        getPreferenceScreen().addPreference(mEnhancedButton4glte);
                    }
                } else {
                    if (findPreference(BUTTON_4G_LTE_KEY) != null) {
                        getPreferenceScreen().removePreference(mEnhancedButton4glte);
                    }
                }
                if (findPreference(BUTTON_4G_LTE_KEY) != null) {
                    mEnhancedButton4glte.setSubId(mPhone.getSubId());
                    boolean enh4glteMode = MtkImsManager.isEnhanced4gLteModeSettingEnabledByUser(
                            this, phoneId) &&
                            MtkImsManager.isNonTtyOrTtyOnVolteEnabled(this, phoneId);
                    mEnhancedButton4glte.setChecked(enh4glteMode);
                    log("[updateEnhanced4GLteSwitchPreference] SubId = " + mPhone.getSubId()
                        + ", enh4glteMode=" + enh4glteMode);
                }
                /// M: update enabled state
                updateEnhanced4glteEnableState();
            }
        }

        private void updateEnhanced4glteEnableState() {
            if (mEnhancedButton4glte != null) {
                boolean inCall = TelecomManager.from(this).isInCall();
                boolean nontty = MtkImsManager.isNonTtyOrTtyOnVolteEnabled(getApplicationContext(),
                        mPhone.getPhoneId());
                /// M: [CT VOLTE] @{
                boolean enableForCtVolte = true;
                int subId = mPhone.getSubId();
                if (TelephonyUtilsEx.isCtVolteEnabled() && TelephonyUtilsEx.isCtSim(subId)) {
                    int settingsNetworkMode = android.provider.Settings.Global.getInt(mPhone
                            .getContext().getContentResolver(),
                            android.provider.Settings.Global.PREFERRED_NETWORK_MODE + subId,
                            Phone.PREFERRED_NT_MODE);
                    enableForCtVolte = TelephonyUtilsEx.isCt4gSim(subId)
                            && (settingsNetworkMode == Phone.NT_MODE_LTE_CDMA_EVDO_GSM_WCDMA
                            || settingsNetworkMode == Phone.NT_MODE_LTE_GSM_WCDMA
                            || settingsNetworkMode == Phone.NT_MODE_LTE_CDMA_AND_EVDO
                            || settingsNetworkMode == Phone.NT_MODE_LTE_ONLY
                            || settingsNetworkMode == Phone.NT_MODE_LTE_WCDMA);
                    if (TelephonyUtilsEx.isCtAutoVolteEnabled()) {
                        enableForCtVolte = true;
                    }
                }
                /// @}
                /// M: [CMCC DUAl VOLTE] @{
                enableForCtVolte = ExtensionManager.getMobileNetworkSettingsExt()
                        .customizeDualVolteOpDisable(subId, enableForCtVolte);
                /// @}
                boolean secondEnabled = isSecondVolteEnabled();
                log("updateEnhanced4glteEnableState, incall = " + inCall + ", nontty = " + nontty
                        + ", enableForCtVolte = " + enableForCtVolte + ", secondEnabled = "
                        + secondEnabled);
                mEnhancedButton4glte.setEnabled(!inCall && nontty && hasActiveSubscriptions()
                        && enableForCtVolte && secondEnabled);
                /// M: [CMCC DUAl VOLTE] @{
                ExtensionManager.getMobileNetworkSettingsExt()
                        .customizeDualVolteOpHide(getPreferenceScreen(),
                                mEnhancedButton4glte, enableForCtVolte);
                /// @}
            }
    }
        /**
         * For [MTK_Enhanced4GLTE]
         * We add our own SwitchPreference, and its own onPreferenceChange call backs.
         * @param preference
         * @param objValue
         * @return
         */
        private boolean onPreferenceChangeMTK(Preference preference, Object objValue) {//
            String volteTitle = getResources().getString(R.string.hd_voice_switch_title);
            String lteTitle = getResources().getString(R.string.enhanced_4g_lte_mode_title);
            log("[onPreferenceChangeMTK] Preference = " + preference.getTitle());
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            if ((mEnhancedButton4glte == preference) || preference.getTitle().equals(volteTitle)
                    || preference.getTitle().equals(lteTitle)) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                Enhanced4GLteSwitchPreference ltePref = (Enhanced4GLteSwitchPreference) preference;
                log("[onPreferenceChangeMTK] IsChecked = " + ltePref.isChecked());
                /// M: [CT VOLTE] @{
                if (TelephonyUtilsEx.isCtVolteEnabled() && TelephonyUtilsEx.isCtSim(
                        mPhone.getSubId())
                        && !ltePref.isChecked()) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    int type = TelephonyManager.getDefault().getNetworkType(mPhone.getSubId());
                    log("network type = " + type);
                    if (TelephonyManager.NETWORK_TYPE_LTE != type
                            && !TelephonyUtilsEx.isRoaming(mPhone)
                            && (TelephonyUtilsEx.getMainPhoneId() == mPhone.getPhoneId()
                            || TelephonyUtilsEx.isBothslotCt4gSim(mSubscriptionManager))) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        if (!TelephonyUtilsEx.isCtAutoVolteEnabled()) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            showVolteUnavailableDialog();
                            return false;
                        }
                    }
                }
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                ltePref.setChecked(!ltePref.isChecked());
                MtkImsManager.setEnhanced4gLteModeSetting(this, ltePref.isChecked(),
                        mPhone.getPhoneId());
                return true;
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            return false;
        }
        /**
         * [CT VOLTE]When network type is not LTE, show dialog.
         */
        private void showVolteUnavailableDialog() {
            log("showVolteUnavailableDialog ...");
            final AlertDialog.Builder builder = new AlertDialog.Builder(this);
            String title = this.getString(R.string.alert_ct_volte_unavailable, PhoneUtils
                    .getSubDisplayName(mPhone.getSubId()));
            Dialog dialog = builder.setMessage(title).setNegativeButton(android.R.string.cancel,
                    new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            log("dialog cancel mEnhanced4GLteSwitchPreference.setchecked  = "
                                    + !mEnhancedButton4glte.isChecked());
                            mEnhancedButton4glte.setChecked(false);

                        }
                    }).setPositiveButton(android.R.string.ok,
                            new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    mEnhancedButton4glte.setChecked(true);
                    log("dialog ok" + " ims set " + mEnhancedButton4glte.isChecked() + " mSlotId = "
                            + SubscriptionManager.getPhoneId(mPhone.getSubId()));
                    MtkImsManager.setEnhanced4gLteModeSetting(MobileNetworkSettings.this,
                            mEnhancedButton4glte.isChecked(), mPhone.getPhoneId());
                }
            }).create();
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnKeyListener(new OnKeyListener() {
                @Override
                public boolean onKey(DialogInterface dialog, int keyCode, KeyEvent event) {
                    if (KeyEvent.KEYCODE_BACK == keyCode) {
                        if (null != dialog) {
                            log("onKey keycode = back"
                                    + "dialog cancel mEnhanced4GLteSwitchPreference.setchecked  = "
                                    + !mEnhancedButton4glte.isChecked());
                            mEnhancedButton4glte.setChecked(false);
                            dialog.dismiss();
                            return true;
                        }
                    }
                    return false;
                }
            });
            mDialog = dialog;
            dialog.show();
        }

        private void addPLMNList(PreferenceScreen prefSet) {
            // add PLMNList, if c2k project the order should under the 4g data only
            int order = prefSet.findPreference(SINGLE_LTE_DATA) != null ?
                    prefSet.findPreference(SINGLE_LTE_DATA).getOrder() : mButtonDataRoam.getOrder();
            mPLMNPreference = new Preference(this);
            mPLMNPreference.setKey(BUTTON_PLMN_LIST);
            mPLMNPreference.setTitle(R.string.plmn_list_setting_title);
            Intent intentPlmn = new Intent();
            intentPlmn.setClassName("com.android.phone",
                    "com.mediatek.settings.PLMNListPreference");
            intentPlmn.putExtra(SubscriptionInfoHelper.SUB_ID_EXTRA, mPhone.getSubId());
            mPLMNPreference.setIntent(intentPlmn);
            mPLMNPreference.setOrder(order + 1);
            prefSet.addPreference(mPLMNPreference);
        }

        private void updateScreenStatus() {
            boolean isIdle = (TelephonyManager.getDefault().getCallState()
                    == TelephonyManager.CALL_STATE_IDLE);
            boolean isShouldEnabled = isIdle && TelephonyUtils.isRadioOn(mPhone.getSubId(), this);
            if (DBG) {
                log("updateScreenStatus:isShouldEnabled = "
                    + isShouldEnabled + ", isIdle = " + isIdle);
            }
            getPreferenceScreen().setEnabled(isShouldEnabled);
            updateCapabilityRelatedPreference(isShouldEnabled);
        }

        /**
         * Whether support c2k LTE or not.
         * @return true if support else false.
         */
        private boolean isC2kLteSupport() {//
            return FeatureOption.isMtkSrlteSupport()
                    || FeatureOption.isMtkSvlteSupport();
        }

        /**
         * Update the preferred network mode item Entries & Values.
         */
        private void updateNetworkModeForLwDsds() {
            /// Get main phone Id;
            /*ITelephonyEx iTelEx = ITelephonyEx.Stub.asInterface(
                    ServiceManager.getService(Context.TELEPHONY_SERVICE_EX));*/
            int mainPhoneId = getMainCapabilityPhoneId();
            /*if (iTelEx != null) {
                try{
                    mainPhoneId = getMainCapabilityPhoneId();
                } catch (RemoteException e) {
                    loge("handleLwDsdsNetworkMode get iTelEx error" + e.getMessage());
                }
            }*/
            /// If the phone main phone we should do nothing special;
            if (DBG) {
                log("handleLwDsdsNetworkMode mainPhoneId = " + mainPhoneId);
            }
						//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
            if (mainPhoneId != mPhone.getPhoneId()) {
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                /// We should compare the user's setting value & modem support info;
                int settingsNetworkMode = android.provider.Settings.Global.getInt(
                        mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE
                        + mPhone.getSubId(), Phone.NT_MODE_GSM_ONLY);
                int currRat = mPhone.getRadioAccessFamily();
                log("updateNetworkModeForLwDsds settingsNetworkMode = "
                        + settingsNetworkMode + "; currRat = " + currRat);
                if ((currRat & RadioAccessFamily.RAF_LTE) == RadioAccessFamily.RAF_LTE) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    String ratProtocol2 = SystemProperties.get("persist.radio.mtk_ps2_rat");
                    if (SystemProperties.get(
                            "ro.mtk_subsidy_lock_support", "0").equals("1") &&
                            !SystemProperties.get("persist.subsidylock", "0").equals("2")) {
																//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                                if (!TelephonyUtils.isSimTypeJio(getApplicationContext(),
                                        mPhone.getSubId()) &&
                                        ratProtocol2.equalsIgnoreCase("L/W/G")) {
																		//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                                    mButtonEnabledNetworks.setEntries(
                                            R.array.preferred_network_mode_choices_multiple);
                                    mButtonEnabledNetworks.setEntryValues(
                                            R.array.preferred_network_mode_values_multiple);
                                }
                                return;
                    }
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    int select = mShow4GForLTE ? R.array.enabled_networks_4g_choices
                            : R.array.enabled_networks_choices;
                    mButtonEnabledNetworks.setEntries(select);
                    mButtonEnabledNetworks.setEntryValues(isC2kLteSupport() ?
                            R.array.enabled_networks_values_c2k : R.array.enabled_networks_values);
                    log("updateNetworkModeForLwDsds mShow4GForLTE = " + mShow4GForLTE);
                } else if ((currRat & RadioAccessFamily.RAF_UMTS) == RadioAccessFamily.RAF_UMTS) {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    // Support 3/2G for WorldMode is uLWG
                    mButtonEnabledNetworks.setEntries(
                            R.array.enabled_networks_except_lte_choices);
                    if (isC2kLteSupport()) {
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_except_lte_values_c2k);
                    } else {
                        mButtonEnabledNetworks.setEntryValues(
                                R.array.enabled_networks_except_lte_values);
                    }
                    // If user select contain LTE, should set UI to 3G;
                    // NT_MODE_LTE_CDMA_AND_EVDO = 8 is the smallest value supporting LTE.
                    if (settingsNetworkMode > Phone.NT_MODE_LTE_CDMA_AND_EVDO) {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        log("updateNetworkModeForLwDsds set network mode to 3G");
                        if (isC2kLteSupport()) {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setValue(
                                    Integer.toString(Phone.NT_MODE_GLOBAL));
                        } else {
														//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                            mButtonEnabledNetworks.setValue(
                                    Integer.toString(Phone.NT_MODE_WCDMA_PREF));
                        }
                        mButtonEnabledNetworks.setSummary(R.string.network_3G);
                    } else {
												//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                        log("updateNetworkModeForLwDsds set to what user select. ");
                        UpdateEnabledNetworksValueAndSummary(settingsNetworkMode);
                    }
                } else {
										//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber());
                    // Only support 2G for WorldMode is uLtTG
                    log("updateNetworkModeForLwDsds set to 2G only.");
                    mButtonEnabledNetworks.setSummary(R.string.network_2G);
                    mButtonEnabledNetworks.setEnabled(false);
                }
            }
        }

        /**
         * Add for update the display of network mode preference.
         * @param enable is the preference or not
         */
        private void updateNetworkModePreference(ListPreference preference, boolean enable) {
            // if airplane mode is on or all SIMs closed, should also dismiss dialog
            if (preference != null) {
                preference.setEnabled(enable);
                if (!enable) {
                    dissmissDialog(preference);
                }
                if (getPreferenceScreen().findPreference(preference.getKey()) != null) {
                    updatePreferredNetworkUIFromDb();
                }
                /// Add for cmcc open market @{
                mOmEx.updateLTEModeStatus(preference);
                /// @}
            }
        }


        /**
         * For C2k Common screen, (3M, 5M).
         * @param preset
         */
        private void handleC2kCommonScreen(PreferenceScreen prefSet) {
            log("--- go to C2k Common (3M, 5M) screen ---");

            if (prefSet.findPreference(BUTTON_PREFERED_NETWORK_MODE) != null) {
                prefSet.removePreference(prefSet.findPreference(BUTTON_PREFERED_NETWORK_MODE));
            }
            if (TelephonyUtilsEx.isCDMAPhone(mPhone)) {
                if (prefSet.findPreference(BUTTON_ENABLED_NETWORKS_KEY) != null) {
                    prefSet.removePreference(prefSet.findPreference(BUTTON_ENABLED_NETWORKS_KEY));
                }
            }
        }

        /**
         * For C2k 3M.
         * @param preset
         */
        private void handleC2k3MScreen(PreferenceScreen prefSet) {
            if (!FeatureOption.isMtkLteSupport() && FeatureOption.isMtkC2k3MSupport()) {

                handleC2kCommonScreen(prefSet);
                log("--- go to C2k 3M ---");

                if (!TelephonyUtilsEx.isCDMAPhone(mPhone)) {
                    mButtonEnabledNetworks.setEntries(R.array.enabled_networks_except_lte_choices);
                    mButtonEnabledNetworks.setEntryValues(
                            R.array.enabled_networks_except_lte_values_c2k);
                }
            }
        }

        /**
         * For C2k OM 4M.
         * @param preset
         */
        private void handleC2k4MScreen(PreferenceScreen prefSet) {
            if (FeatureOption.isMtkLteSupport() && FeatureOption.isMtkC2k4MSupport()) {
                log("--- go to C2k 4M ---");

                if (PhoneConstants.PHONE_TYPE_GSM == mPhone.getPhoneType()) {
                    mButtonEnabledNetworks.setEntries(
                            R.array.enabled_networks_except_td_cdma_3g_choices);
                    mButtonEnabledNetworks.setEntryValues(
                            R.array.enabled_networks_except_td_cdma_3g_values);
                }
            }
        }

        /**
         * For C2k 5M.
         * Under 5M(CLLWG).
         * @param prefSet
         */
        private void handleC2k5MScreen(PreferenceScreen prefSet) {
            if (FeatureOption.isMtkLteSupport() && FeatureOption.isMtkC2k5MSupport()) {

                handleC2kCommonScreen(prefSet);
                log("--- go to c2k 5M ---");

                if (!TelephonyUtilsEx.isCDMAPhone(mPhone)) {
                    mButtonEnabledNetworks.setEntries(R.array.enabled_networks_4g_choices);
                    mButtonEnabledNetworks.setEntryValues(R.array.enabled_networks_values_c2k);
                }
            }
        }

        /**
         * Get main capability phone ID.
         *
         * @return Phone ID with main capability
         */
        public static int getMainCapabilityPhoneId() {
            int phoneId = 0;
            phoneId = SystemProperties.getInt(MtkPhoneConstants.PROPERTY_CAPABILITY_SWITCH, 1) - 1;
            //Log.d(LOG_TAG, "[RadioCapSwitchUtil] getMainCapabilityPhoneId " + phoneId);
            return phoneId;
        }

        /// M: if set fail, restore the preferred network type
        private void restorePreferredNetworkTypeIfNeeded(Message msg) {
            AsyncResult ar = (AsyncResult) msg.obj;
            if (ar.exception != null && mPreNetworkMode != -1 && mPhone != null) {
                final int phoneSubId = mPhone.getSubId();
                log("set failed, reset preferred network mode to " + mPreNetworkMode + ", sub id = "
                        + phoneSubId);
                //android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", Settings.Global.putInt mPreNetworkMode = " + mPreNetworkMode);
                android.provider.Settings.Global.putInt(mPhone.getContext().getContentResolver(),
                        android.provider.Settings.Global.PREFERRED_NETWORK_MODE + phoneSubId,
                        mPreNetworkMode);
            }
            mPreNetworkMode = -1;
        }

        /// M: [CT VOLTE]
        private ContentObserver mContentObserver = new ContentObserver(new Handler()) {
            @Override
            public void onChange(boolean selfChange) {
                log("onChange...");
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", mContentObserver ======================================");
                updateEnhanced4GLteSwitchPreference();
            }
        };

        /// M: [CT VOLTE Network UI]
        private ContentObserver mNetworkObserver = new ContentObserver(new Handler()) {
            @Override
            public void onChange(boolean selfChange) {
                log("mNetworkObserver onChange...");
								//android.util.Log.d("ChenMin0112", "" + " " + getLineNumber() + ", mContentObserver ======================================");
                updateBody();
            }
        };

        private boolean isVolteEnabled() {
            boolean isVolteEnabled = ImsManager.isVolteEnabledByPlatform(this);
            if (SystemProperties.getInt("persist.mtk_mims_support", 1) > 1) {
                isVolteEnabled = ImsManager.isVolteEnabledByPlatform(this, mPhone.getPhoneId());
            }
            return isVolteEnabled;
        }

        private boolean isWfcEnabled() {
            boolean isWfcEnabled = ImsManager.isWfcEnabledByPlatform(this);
            if (SystemProperties.getInt("persist.mtk_mims_support", 1) > 1) {
                isWfcEnabled = ImsManager.isWfcEnabledByPlatform(this, mPhone.getPhoneId());
            }
            return isWfcEnabled;
        }

        private boolean isSecondVolteEnabled() {
            if (!TelephonyUtilsEx.isBothslotCtSim(mSubscriptionManager)) {
                return true;
            }
            if (TelephonyUtilsEx.getMainPhoneId() == mPhone.getPhoneId()) {
                return true;
            } else {
                return false;
            }
        }
				
				public static String getLineNumber(){
	        StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();       
	        if (stackTrace.length < 4) {
	        	return "";
	        }
	        String fileName = stackTrace[3].getFileName();
	        String methodName = stackTrace[3].getMethodName();
	        int LineNumber = stackTrace[3].getLineNumber();
        
	        return "file = " + fileName + ", method = " + methodName + ", Line = " + String.valueOf(LineNumber);
    		}
				
}
