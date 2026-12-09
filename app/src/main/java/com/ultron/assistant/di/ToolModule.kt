package com.ultron.assistant.di

import com.ultron.assistant.data.intelligence.SelfKnowledgeEngine
import com.ultron.assistant.data.tools.AndroidDeviceBridge
import com.ultron.assistant.domain.intelligence.SelfInvestigationGateway
import com.ultron.assistant.domain.tools.DeviceGateway
import com.ultron.assistant.domain.tools.UltronTool
import com.ultron.assistant.domain.tools.builtins.AppsLaunchTool
import com.ultron.assistant.domain.tools.builtins.AppsListTool
import com.ultron.assistant.domain.tools.builtins.CalendarManageTool
import com.ultron.assistant.domain.tools.builtins.CalculatorTool
import com.ultron.assistant.domain.tools.builtins.CommsSendMessageTool
import com.ultron.assistant.domain.tools.builtins.ContactsSearchTool
import com.ultron.assistant.domain.tools.builtins.DeviceControlTool
import com.ultron.assistant.domain.tools.builtins.BatchMoveFilesTool
import com.ultron.assistant.domain.tools.builtins.CreateCronTaskTool
import com.ultron.assistant.domain.tools.builtins.DeleteCronTaskTool
import com.ultron.assistant.domain.tools.builtins.ListCronTasksTool
import com.ultron.assistant.domain.tools.builtins.CreateFolderTool
import com.ultron.assistant.domain.tools.builtins.DeleteFileTool
import com.ultron.assistant.domain.tools.builtins.DuckDuckGoSearchTool
import com.ultron.assistant.domain.tools.builtins.ExtractTextTool
import com.ultron.assistant.domain.tools.builtins.ListFilesTool
import com.ultron.assistant.domain.tools.builtins.MacroRecordTool
import com.ultron.assistant.domain.tools.builtins.MacroRunTool
import com.ultron.assistant.domain.tools.builtins.MoveFileTool
import com.ultron.assistant.domain.tools.builtins.ScreenActTool
import com.ultron.assistant.domain.tools.builtins.ScreenObserveTool
import com.ultron.assistant.domain.tools.builtins.NavigationMapsTool
import com.ultron.assistant.domain.tools.builtins.NotificationsReadReplyTool
import com.ultron.assistant.domain.tools.builtins.PhoneCallTool
import com.ultron.assistant.domain.tools.builtins.OrganizeDirectoryTool
import com.ultron.assistant.domain.tools.builtins.ReadFileTool
import com.ultron.assistant.domain.tools.builtins.SearchFilesTool
import com.ultron.assistant.domain.tools.builtins.WriteFileTool
import com.ultron.assistant.domain.tools.builtins.ClipboardReadTool
import com.ultron.assistant.domain.tools.builtins.ClipboardWriteTool
import com.ultron.assistant.domain.tools.builtins.ClockAlarmTool
import com.ultron.assistant.domain.tools.builtins.ClockTimerTool
import com.ultron.assistant.domain.tools.builtins.ConversationSearchTool
import com.ultron.assistant.domain.tools.builtins.DeviceFlashlightTool
import com.ultron.assistant.domain.tools.builtins.DeviceSettingsOpenTool
import com.ultron.assistant.domain.tools.builtins.DeviceStatusTool
import com.ultron.assistant.domain.tools.builtins.GenerateImageTool
import com.ultron.assistant.domain.tools.builtins.HttpFetchAllowlistedTool
import com.ultron.assistant.domain.tools.builtins.LearnUserPreferenceTool
import com.ultron.assistant.domain.tools.builtins.MemoryForgetTool
import com.ultron.assistant.domain.tools.builtins.MemorySaveTool
import com.ultron.assistant.domain.tools.builtins.MemorySearchTool
import com.ultron.assistant.domain.tools.builtins.ReminderCreateDraftTool
import com.ultron.assistant.domain.tools.builtins.RememberFactTool
import com.ultron.assistant.domain.tools.builtins.SystemArchitectureTool
import com.ultron.assistant.domain.tools.builtins.SystemCapabilitiesTool
import com.ultron.assistant.domain.tools.builtins.SystemFailureInvestigatorTool
import com.ultron.assistant.domain.tools.builtins.SystemGrepSourceTool
import com.ultron.assistant.domain.tools.builtins.SystemImprovementProposeTool
import com.ultron.assistant.domain.tools.builtins.SystemImprovementTool
import com.ultron.assistant.domain.tools.builtins.SystemProposeFixTool
import com.ultron.assistant.domain.tools.builtins.SystemReadSourceFullTool
import com.ultron.assistant.domain.tools.builtins.SystemReadSourceTool
import com.ultron.assistant.domain.tools.builtins.SystemReadinessTool
import com.ultron.assistant.domain.tools.builtins.SystemRunSelfTestsTool
import com.ultron.assistant.domain.tools.builtins.SystemScanBugsTool
import com.ultron.assistant.domain.tools.builtins.SystemVerifySourceIntegrityTool
import com.ultron.assistant.domain.tools.builtins.TimeNowTool
import com.ultron.assistant.domain.tools.builtins.UrlOpenTool
import com.ultron.assistant.domain.tools.builtins.UpdateAgentSoulTool
import com.ultron.assistant.domain.tools.builtins.WebSearchOpenTool
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class ToolModule {
    @Binds @IntoSet abstract fun timeNow(tool: TimeNowTool): UltronTool
    @Binds @IntoSet abstract fun conversationSearch(tool: ConversationSearchTool): UltronTool
    @Binds @IntoSet abstract fun reminderDraft(tool: ReminderCreateDraftTool): UltronTool
    @Binds @IntoSet abstract fun httpFetch(tool: HttpFetchAllowlistedTool): UltronTool
    @Binds @IntoSet abstract fun systemReadiness(tool: SystemReadinessTool): UltronTool
    @Binds @IntoSet abstract fun systemReadSource(tool: SystemReadSourceTool): UltronTool
    @Binds @IntoSet abstract fun systemReadSourceFull(tool: SystemReadSourceFullTool): UltronTool
    @Binds @IntoSet abstract fun systemGrepSource(tool: SystemGrepSourceTool): UltronTool
    @Binds @IntoSet abstract fun systemScanBugs(tool: SystemScanBugsTool): UltronTool
    @Binds @IntoSet abstract fun systemRunSelfTests(tool: SystemRunSelfTestsTool): UltronTool
    @Binds @IntoSet abstract fun systemProposeFix(tool: SystemProposeFixTool): UltronTool
    @Binds @IntoSet abstract fun systemVerifySourceIntegrity(tool: SystemVerifySourceIntegrityTool): UltronTool
    @Binds @IntoSet abstract fun systemCapabilities(tool: SystemCapabilitiesTool): UltronTool
    @Binds @IntoSet abstract fun systemArchitecture(tool: SystemArchitectureTool): UltronTool
    @Binds @IntoSet abstract fun systemFailure(tool: SystemFailureInvestigatorTool): UltronTool
    @Binds @IntoSet abstract fun systemImprovementReview(tool: SystemImprovementTool): UltronTool
    @Binds @IntoSet abstract fun systemImprovementPropose(tool: SystemImprovementProposeTool): UltronTool
    @Binds @IntoSet abstract fun deviceStatus(tool: DeviceStatusTool): UltronTool
    @Binds @IntoSet abstract fun calculator(tool: CalculatorTool): UltronTool
    @Binds @IntoSet abstract fun appsList(tool: AppsListTool): UltronTool
    @Binds @IntoSet abstract fun appsLaunch(tool: AppsLaunchTool): UltronTool
    @Binds @IntoSet abstract fun clockTimer(tool: ClockTimerTool): UltronTool
    @Binds @IntoSet abstract fun clockAlarm(tool: ClockAlarmTool): UltronTool
    @Binds @IntoSet abstract fun clipboardRead(tool: ClipboardReadTool): UltronTool
    @Binds @IntoSet abstract fun clipboardWrite(tool: ClipboardWriteTool): UltronTool
    @Binds @IntoSet abstract fun memorySave(tool: MemorySaveTool): UltronTool
    @Binds @IntoSet abstract fun memorySearch(tool: MemorySearchTool): UltronTool
    @Binds @IntoSet abstract fun memoryForget(tool: MemoryForgetTool): UltronTool
    @Binds @IntoSet abstract fun hermesLearn(tool: LearnUserPreferenceTool): UltronTool
    @Binds @IntoSet abstract fun hermesRemember(tool: RememberFactTool): UltronTool
    @Binds @IntoSet abstract fun hermesSoul(tool: UpdateAgentSoulTool): UltronTool
    @Binds @IntoSet abstract fun galleryGenerate(tool: GenerateImageTool): UltronTool
    @Binds @IntoSet abstract fun webSearchOpen(tool: WebSearchOpenTool): UltronTool
    @Binds @IntoSet abstract fun urlOpen(tool: UrlOpenTool): UltronTool
    @Binds @IntoSet abstract fun deviceFlashlight(tool: DeviceFlashlightTool): UltronTool
    @Binds @IntoSet abstract fun deviceSettings(tool: DeviceSettingsOpenTool): UltronTool
    @Binds @IntoSet abstract fun cronCreate(tool: CreateCronTaskTool): UltronTool
    @Binds @IntoSet abstract fun cronList(tool: ListCronTasksTool): UltronTool
    @Binds @IntoSet abstract fun cronDelete(tool: DeleteCronTaskTool): UltronTool
    @Binds @IntoSet abstract fun storageList(tool: ListFilesTool): UltronTool
    @Binds @IntoSet abstract fun storageRead(tool: ReadFileTool): UltronTool
    @Binds @IntoSet abstract fun storageWrite(tool: WriteFileTool): UltronTool
    @Binds @IntoSet abstract fun storageCreateFolder(tool: CreateFolderTool): UltronTool
    @Binds @IntoSet abstract fun storageMove(tool: MoveFileTool): UltronTool
    @Binds @IntoSet abstract fun storageBatchMove(tool: BatchMoveFilesTool): UltronTool
    @Binds @IntoSet abstract fun storageSearch(tool: SearchFilesTool): UltronTool
    @Binds @IntoSet abstract fun storageOrganize(tool: OrganizeDirectoryTool): UltronTool
    @Binds @IntoSet abstract fun storageDelete(tool: DeleteFileTool): UltronTool
    @Binds @IntoSet abstract fun documentExtract(tool: ExtractTextTool): UltronTool
    @Binds @IntoSet abstract fun webSearchDuckDuckGo(tool: DuckDuckGoSearchTool): UltronTool
    @Binds @IntoSet abstract fun contactsSearch(tool: ContactsSearchTool): UltronTool
    @Binds @IntoSet abstract fun phoneCall(tool: PhoneCallTool): UltronTool
    @Binds @IntoSet abstract fun commsSend(tool: CommsSendMessageTool): UltronTool
    @Binds @IntoSet abstract fun deviceControl(tool: DeviceControlTool): UltronTool
    @Binds @IntoSet abstract fun calendarManage(tool: CalendarManageTool): UltronTool
    @Binds @IntoSet abstract fun navigationMaps(tool: NavigationMapsTool): UltronTool
    @Binds @IntoSet abstract fun notificationsReadReply(tool: NotificationsReadReplyTool): UltronTool
    @Binds @IntoSet abstract fun screenObserve(tool: ScreenObserveTool): UltronTool
    @Binds @IntoSet abstract fun screenAct(tool: ScreenActTool): UltronTool
    @Binds @IntoSet abstract fun macroRecord(tool: MacroRecordTool): UltronTool
    @Binds @IntoSet abstract fun macroRun(tool: MacroRunTool): UltronTool

    @Binds abstract fun deviceGateway(impl: AndroidDeviceBridge): DeviceGateway
    @Binds abstract fun selfInvestigationGateway(impl: SelfKnowledgeEngine): SelfInvestigationGateway
}
